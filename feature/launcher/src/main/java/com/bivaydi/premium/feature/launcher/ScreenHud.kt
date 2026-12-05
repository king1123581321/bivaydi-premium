package com.bivaydi.premium.feature.launcher

import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.bivaydi.premium.core.ui.displayNumber
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.hud.Maneuver
import kotlinx.coroutines.delay

/**
 * EKRAN HUD'u (docs/design/cluster-hud-7x7-spec.md, B bölümü): torpidodaki telefon/tablet ya da orta ekran
 * için saf siyah (#000000) tam ekran görünüm; ön cam yansıması için ayna modu.
 *
 * Aracın KENDİ ön cam HUD'u bu tasarımları çizemez: ona yalnız [com.bivaydi.premium.core.vehicle.hud.BydHudPackets]
 * ile ok/mesafe/sokak gider (CLAUDE.md'deki dar istisna) ve bu dosya o yola hiçbir şey eklemez.
 */
enum class HudDesign(val title: String, val subtitle: String) {
    PURE_SPEED("Pure Speed", "Yalnız dev hız, sınır rozeti, vites"),
    NAV_FIRST("Nav-First", "Büyük dönüş oku ve mesafe, sağda hız"),
    DYNAMIC_ARC("Dynamic Arc", "Hız çevresinde güç yayı; sınır aşımında kırmızı"),
    SPORT_SHIFT("Sport Shift", "10 segment güç barı, vites ve hız"),
    ECO_GLIDE("Eco Glide", "Rejen/tüketim barı, menzil ve hız"),
    ADAS_LANE("ADAS Lane", "Kamera tahmini şerit ve takip aralığı"),
    RALLY_PACE("Rally Pace", "Büyük manevra, mesafe, yön"),
}

/** Ayna ekseni (AppSettings.hudMirrorAxis). */
enum class HudMirrorAxis(val label: String) {
    /** scaleY = −1: cihazın üst kenarı cama dönük, ön cam yansıması. */
    VERTICAL("Dikey (ön cam)"),
    /** scaleX = −1: cihaz ters (üst kenarı sürücüye dönük). */
    HORIZONTAL("Yatay"),
}

private const val HW = 1200f
private const val HH = 450f

/** Ekran HUD tasarım alanı en-boy oranı (önizlemeler için). */
const val HUD_ASPECT = HW / HH

/** Ayna dönüşümü: yalnız çizimi çevirir, dokunma alanı değişmez. */
fun Modifier.hudMirror(mirrored: Boolean, axis: HudMirrorAxis): Modifier =
    if (!mirrored) this else this.graphicsLayer {
        if (axis == HudMirrorAxis.VERTICAL) scaleY = -1f else scaleX = -1f
    }

@Composable
fun ScreenHudView(
    design: HudDesign,
    t: CockpitTelemetry,
    mirrored: Boolean,
    axis: HudMirrorAxis,
    modifier: Modifier = Modifier,
) {
    Box(modifier.background(Cockpit.HudBlack).hudMirror(mirrored, axis)) {
        DesignCanvas(HW, HH, Modifier.fillMaxSize()) {
            when (design) {
                HudDesign.PURE_SPEED -> HudPureSpeed(t)
                HudDesign.NAV_FIRST -> HudNavFirst(t)
                HudDesign.DYNAMIC_ARC -> HudDynamicArc(t)
                HudDesign.SPORT_SHIFT -> HudSportShift(t)
                HudDesign.ECO_GLIDE -> HudEcoGlide(t)
                HudDesign.ADAS_LANE -> HudAdasLane(t)
                HudDesign.RALLY_PACE -> HudRallyPace(t)
            }
        }
    }
}

/**
 * Tam ekran Ekran HUD'u: sistem çubukları gizli, ekran açık ve en parlak; dokununca/geri ile kapanır.
 * Yalnız gerçek rota talimatı gösterilir (test talimatı yok).
 */
@Composable
fun ScreenHudFullscreen(
    design: HudDesign,
    t: CockpitTelemetry,
    mirrored: Boolean,
    axis: HudMirrorAxis,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val view = LocalView.current
        DisposableEffect(view) {
            val window = (view.parent as? DialogWindowProvider)?.window
            if (window != null) {
                window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
                window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                window.attributes = window.attributes.apply { screenBrightness = 1f }
                WindowCompat.getInsetsController(window, view).apply {
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(WindowInsetsCompat.Type.systemBars())
                }
            }
            onDispose { }
        }
        var hint by remember { mutableStateOf(true) }
        LaunchedEffect(Unit) { delay(4_000); hint = false }
        Box(
            Modifier.fillMaxSize().background(Cockpit.HudBlack)
                .pointerInput(Unit) { detectTapGestures { onDismiss() } },
        ) {
            ScreenHudView(design, t, mirrored, axis, Modifier.fillMaxSize())
            // İpucu aynalanmaz (kurulum sırasında doğrudan okunur), birkaç saniye sonra kaybolur.
            AnimatedVisibility(hint, exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp)) {
                Text("Kapatmak için dokunun", style = textStyle(16.sp, FontWeight.Medium, Cockpit.Muted))
            }
        }
    }
}

// ---------------------------------------------------------------- ortak

@Composable
private fun DesignScope.HudLimit(limit: Int, over: Boolean, sizeU: Int) {
    Box(
        Modifier.size(sizeU.u).clip(CircleShape).border((sizeU * 0.08f).u, Cockpit.Red, CircleShape)
            .background(if (over) Cockpit.Red.copy(alpha = 0.25f) else Color.Transparent),
        contentAlignment = Alignment.Center,
    ) { Text("$limit", style = textStyle((sizeU * 0.4f).su, FontWeight.Bold, Color.White), maxLines = 1) }
}

private fun primary(t: CockpitTelemetry): Color = cockpitColor(CockpitMath.speedTone(t.speedKmh, t.speedLimitKmh), normal = Color.White)

// ---------------------------------------------------------------- 1 · Pure Speed

@Composable
private fun DesignScope.HudPureSpeed(t: CockpitTelemetry) {
    val speed = animatedSpeed(t)
    val over = CockpitMath.isOverLimit(t.speedKmh, t.speedLimitKmh)
    Row(Modifier.at(0, 0, 1200, 450), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Text(CockpitMath.speedText(speed), style = displayNumber(320.su, FontWeight.Bold, primary(t)), maxLines = 1)
        Spacer(Modifier.width(50.u))
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.u)) {
            t.speedLimitKmh?.let { HudLimit(it, over, 120) }
            Text(CockpitMath.gearLabel(t.gear), style = displayNumber(70.su, FontWeight.Bold, Cockpit.Green), maxLines = 1)
        }
    }
}

// ---------------------------------------------------------------- 2 · Nav-First

@Composable
private fun DesignScope.HudNavFirst(t: CockpitTelemetry) {
    val speed = animatedSpeed(t)
    val ins = t.instruction
    Row(Modifier.at(60, 40, 720, 370), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(36.u)) {
        TurnGlyph(ins?.maneuver ?: Maneuver.STRAIGHT, if (ins != null) Color.White else Cockpit.Track, Modifier.size(230.u))
        Column {
            Text(ins?.let { distanceText(it.distanceMeters) } ?: "—", style = displayNumber(120.su, FontWeight.Bold, if (ins != null) Cockpit.Blue else Cockpit.Muted), maxLines = 1)
            Text(
                ins?.street?.takeIf { it.isNotBlank() } ?: if (ins == null) "Rota yok" else " ",
                style = textStyle(44.su, FontWeight.Medium, Color(0xFFB0B8C8)), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
    Column(Modifier.at(800, 40, 360, 370), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(CockpitMath.speedText(speed), style = displayNumber(230.su, FontWeight.Bold, primary(t)), maxLines = 1)
        Text("KM/S", style = eyebrow(30.su, Cockpit.Muted))
    }
}

// ---------------------------------------------------------------- 3 · Dynamic Arc

@Composable
private fun DesignScope.HudDynamicArc(t: CockpitTelemetry) {
    val speed = animatedSpeed(t)
    val power = animatedPowerRatio(t)
    val over = CockpitMath.isOverLimit(t.speedKmh, t.speedLimitKmh)
    Canvas(Modifier.at(375, 0, 450, 450)) {
        val stroke = 16f * k
        val r = size.minDimension / 2f - stroke * 1.5f
        // Sınır aşımı: tam kırmızı çerçeve
        if (over) drawCircle(Cockpit.Red, r + stroke * 1.2f, style = androidx.compose.ui.graphics.drawscope.Stroke(5f * k))
        cockpitArc(Color.White, 140f, 260f, r, stroke, alpha = 0.12f)
        if (t.powerKw != null) {
            val c = if (over) Cockpit.Red else if (power < 0f) Cockpit.Green else Cockpit.Cyan
            cockpitArc(c, 140f, 260f * CockpitMath.absRatio(power), r, stroke)
        }
    }
    Column(Modifier.at(375, 80, 450, 300), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(CockpitMath.speedText(speed), style = displayNumber(190.su, FontWeight.Bold, primary(t)), maxLines = 1)
        Text(
            "LİMİT ${t.speedLimitKmh ?: "—"}",
            style = textStyle(34.su, FontWeight.Bold, if (over) Cockpit.Red else Cockpit.Cyan), maxLines = 1,
        )
    }
    Text(
        CockpitMath.kwText(t.powerKw), style = textStyle(34.su, FontWeight.SemiBold, cockpitColor(CockpitMath.powerTone(t.powerKw), normal = Cockpit.Muted, power = Cockpit.Cyan)),
        maxLines = 1, modifier = Modifier.at(880, 200, 300, 50),
    )
}

// ---------------------------------------------------------------- 4 · Sport Shift

@Composable
private fun DesignScope.HudSportShift(t: CockpitTelemetry) {
    val speed = animatedSpeed(t)
    val power = animatedPowerRatio(t)
    val regen = power < 0f
    val lit = CockpitMath.litSegments(CockpitMath.absRatio(power).takeIf { t.powerKw != null }, 10)
    Row(Modifier.at(220, 40, 760, 40), horizontalArrangement = Arrangement.spacedBy(14.u)) {
        repeat(10) { i ->
            // #30D158 → #FF453A geçişi; rejen tümü yeşil
            val c = when {
                i >= lit -> Color(0xFF1C1C1E)
                regen -> Cockpit.Green
                else -> lerp(Cockpit.Green, Cockpit.Red, i / 9f)
            }
            Box(Modifier.weight(1f).fillMaxHeight().background(c))
        }
    }
    Row(Modifier.at(0, 100, 1200, 330), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        // Vites: OverDrive P/R/N/D (EV'de "M3" yok)
        Text(CockpitMath.gearLabel(t.gear), style = displayNumber(170.su, FontWeight.Black, Cockpit.Amber), maxLines = 1)
        Spacer(Modifier.width(70.u))
        Text(CockpitMath.speedText(speed), style = displayNumber(270.su, FontWeight.Bold, primary(t)), maxLines = 1)
    }
}

// ---------------------------------------------------------------- 5 · Eco Glide

@Composable
private fun DesignScope.HudEcoGlide(t: CockpitTelemetry) {
    val speed = animatedSpeed(t)
    val power = animatedPowerRatio(t)
    Column(Modifier.at(0, 10, 1200, 290), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(CockpitMath.speedText(speed), style = displayNumber(250.su, FontWeight.Bold, primary(t)), maxLines = 1)
    }
    // Çift yönlü bar: ortada sıfır, sola rejen (yeşil), sağa tüketim (mavi)
    Row(Modifier.at(200, 310, 800, 40), verticalAlignment = Alignment.CenterVertically) {
        Text("REJEN", style = eyebrow(24.su, Cockpit.Green), modifier = Modifier.width(110.u))
        Box(Modifier.weight(1f).height(22.u).clip(RoundedCornerShape(11.u)).background(Color(0xFF1F242D))) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.CenterEnd) {
                    val f = if (t.powerKw != null && power < 0f) CockpitMath.absRatio(power) else 0f
                    if (f > 0f) Box(Modifier.fillMaxWidth(f).fillMaxHeight().clip(RoundedCornerShape(11.u)).background(Cockpit.Green))
                }
                Box(Modifier.width(4.u).fillMaxHeight().background(Color.White.copy(alpha = 0.5f)))
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                    val f = if (t.powerKw != null && power > 0f) CockpitMath.absRatio(power) else 0f
                    if (f > 0f) Box(Modifier.fillMaxWidth(f).fillMaxHeight().clip(RoundedCornerShape(11.u)).background(Cockpit.Blue))
                }
            }
        }
        Text("GÜÇ", style = eyebrow(24.su, Cockpit.Blue), modifier = Modifier.padding(start = 20.u).width(90.u))
    }
    Text(
        "${CockpitMath.rangeText(t.rangeKm)}  ·  ${CockpitMath.socText(t.socPercent)}",
        style = textStyle(44.su, FontWeight.SemiBold, cockpitColor(CockpitMath.rangeTone(t.rangeKm, t.socPercent), normal = Cockpit.Green)),
        maxLines = 1, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.at(0, 370, 1200, 60),
    )
}

// ---------------------------------------------------------------- 6 · ADAS Lane

/**
 * Şerit + takip aralığı YALNIZ AR ekranındaki kamera tahmininden ([CockpitTelemetry.gapSeconds],
 * [CockpitTelemetry.laneOffset]). Aracın ACC/şerit sistemi okunmaz; "ACC aktif" gibi bir iddia gösterilmez.
 */
@Composable
private fun DesignScope.HudAdasLane(t: CockpitTelemetry) {
    val speed = animatedSpeed(t)
    val gap = t.gapSeconds
    val lane = t.laneOffset
    val gapColor = when {
        gap == null -> Cockpit.Muted
        gap < 1.0f -> Cockpit.Red
        gap < 1.8f -> Cockpit.Amber
        else -> Cockpit.Green
    }
    Canvas(Modifier.at(80, 40, 460, 370)) {
        val w = size.width
        val h = size.height
        // Araç şeridin ortasında sabit; şerit çizgileri tahmini yanal konuma göre kayar.
        val shift = -(lane ?: 0f) * w * 0.5f
        val lineColor = if (lane != null) Cockpit.Blue else Color.White.copy(alpha = 0.25f)
        val effect = if (lane != null) null else PathEffect.dashPathEffect(floatArrayOf(24f * k, 18f * k))
        drawLine(lineColor, Offset(w * 0.38f + shift * 0.3f, 0f), Offset(w * 0.02f + shift, h), 8f * k, StrokeCap.Round, effect)
        drawLine(lineColor, Offset(w * 0.62f + shift * 0.3f, 0f), Offset(w * 0.98f + shift, h), 8f * k, StrokeCap.Round, effect)
        // Öndeki araç: aralık kısaldıkça aşağı (yakına) iner
        if (gap != null) {
            val y = h * (0.15f + 0.6f * (1f - (gap / 3f).coerceIn(0f, 1f)))
            val half = w * (0.10f + 0.14f * (y / h))
            drawLine(gapColor, Offset(w / 2 - half + shift * (y / h), y), Offset(w / 2 + half + shift * (y / h), y), 14f * k, StrokeCap.Round)
        }
    }
    Column(Modifier.at(600, 30, 560, 390), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(CockpitMath.speedText(speed), style = displayNumber(220.su, FontWeight.Bold, primary(t)), maxLines = 1)
        Text("TAKİP ${CockpitMath.gapText(gap)}", style = textStyle(46.su, FontWeight.Bold, gapColor), maxLines = 1)
        Text(
            if (gap != null || lane != null) "Kamera tahmini" else "AR kamera kapalı",
            style = textStyle(26.su, FontWeight.Medium, Cockpit.Muted), maxLines = 1,
        )
    }
}

// ---------------------------------------------------------------- 7 · Rally Pace

@Composable
private fun DesignScope.HudRallyPace(t: CockpitTelemetry) {
    val speed = animatedSpeed(t)
    val ins = t.instruction
    Column(Modifier.at(40, 30, 340, 390), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        TurnGlyph(ins?.maneuver ?: Maneuver.STRAIGHT, if (ins != null) Cockpit.Amber else Cockpit.Track, Modifier.size(210.u))
        Text(ins?.let { distanceText(it.distanceMeters) } ?: "—", style = displayNumber(64.su, FontWeight.Bold, if (ins != null) Cockpit.Amber else Cockpit.Muted), maxLines = 1)
    }
    Box(Modifier.at(380, 30, 500, 390), contentAlignment = Alignment.Center) {
        Text(CockpitMath.speedText(speed), style = displayNumber(280.su, FontWeight.Black, primary(t)), maxLines = 1)
    }
    Column(Modifier.at(890, 60, 290, 330), verticalArrangement = Arrangement.Center) {
        Text(CockpitMath.gearLabel(t.gear), style = displayNumber(90.su, FontWeight.Bold, Color.White), maxLines = 1)
        Text(CockpitMath.headingText(t.headingDeg), style = textStyle(38.su, FontWeight.SemiBold, Color(0xFFB0B8C8)), maxLines = 1)
        t.speedLimitKmh?.let {
            Text("SINIR $it", style = textStyle(34.su, FontWeight.Bold, if (CockpitMath.isOverLimit(t.speedKmh, it)) Cockpit.Red else Cockpit.Muted), maxLines = 1)
        }
    }
}
