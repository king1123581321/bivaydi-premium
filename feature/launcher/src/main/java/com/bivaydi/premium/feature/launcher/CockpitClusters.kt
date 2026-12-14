package com.bivaydi.premium.feature.launcher

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.CarTokens
import com.bivaydi.premium.core.ui.ClusterTheme
import com.bivaydi.premium.core.ui.displayNumber
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.hud.Maneuver
import kotlin.math.cos
import kotlin.math.sin

/**
 * 7 kadran tasarımı (docs/design/cluster-hud-7x7-spec.md, A bölümü), 1920×720 tasarım biriminde.
 * Seal U EV uyarlaması: devir yerine batarya gücü oranı (±[CockpitMath.POWER_SCALE_KW] kW), yağ sıcaklığı ve
 * G-kuvveti yok (araçta/uygulamada doğrulanmış kaynak yok), eğim/yatma yerine GPS yönü + rakımı.
 */

// ---------------------------------------------------------------- ortak renkler (spec)

internal object Cockpit {
    /** Kadran zemini #0F1115. */
    val Bg = CarTokens.BackgroundPrimary
    val Card = CarTokens.SurfaceCard
    val Track = Color(0xFF232833)
    val Text = CarTokens.TextPrimary
    val Muted = CarTokens.TextSecondary
    val Blue = CarTokens.AccentPrimary
    val Green = CarTokens.AccentSuccess
    val Amber = CarTokens.AccentWarning
    /** Hız sınırı aşımı #FF453A. */
    val Red = ApplePalette.Dark.red
    val Cyan = Color(0xFF00F0FF)
    /** HUD zemini: saf OLED siyahı. */
    val HudBlack = Color(0xFF000000)
}

/**
 * Kokpit kadranlarının (7 tasarım) renkleri. Varsayılan = [Cockpit] (spec). "Kadran temayı izlesin" açıkken
 * [from] seçili temanın vurgusunu (etkileşim/güç yayları, dönüş kartı) ve ikincil vurgusunu (Retro neon) alır; kadran
 * hep koyudur (OLED zemin), bu yüzden vurgular koyu zemine göre okunur yapılır. Anlam renkleri (yeşil şarj/rejen,
 * turuncu uyarı, kırmızı sınır aşımı) ve yazılar değişmez.
 */
@androidx.compose.runtime.Immutable
internal data class CockpitColors(
    val Bg: Color = Cockpit.Bg,
    val Card: Color = Cockpit.Card,
    val Track: Color = Cockpit.Track,
    val Text: Color = Cockpit.Text,
    val Muted: Color = Cockpit.Muted,
    val Blue: Color = Cockpit.Blue,
    val Green: Color = Cockpit.Green,
    val Amber: Color = Cockpit.Amber,
    val Red: Color = Cockpit.Red,
    val Cyan: Color = Cockpit.Cyan,
    /** Nav-Centric dönüş kartı zemini (vurgu tonlu koyu kart). */
    val NavCard: Color = Color(0xFF162032),
) {
    companion object {
        val Default = CockpitColors()

        fun from(p: ApplePalette): CockpitColors {
            if (!ClusterTheme.hasThemeAccent(p)) return Default
            val blue = ClusterTheme.readableAccent(p.blue, dark = true)
            val cyan = if (ClusterTheme.hasThemeAccent2(p)) ClusterTheme.readableAccent(p.indigo, dark = true) else Cockpit.Cyan
            return CockpitColors(
                Card = lerp(Cockpit.Card, blue, 0.05f),
                Track = lerp(Cockpit.Track, blue, 0.10f),
                Blue = blue,
                Cyan = cyan,
                NavCard = lerp(Cockpit.Card, blue, 0.14f),
            )
        }
    }
}

internal val LocalCockpitColors = androidx.compose.runtime.staticCompositionLocalOf { CockpitColors.Default }

internal fun cockpitColor(t: Tone, normal: Color = Cockpit.Text, power: Color = Cockpit.Blue): Color = when (t) {
    Tone.NORMAL -> normal
    Tone.ALERT -> Cockpit.Red
    Tone.WARNING -> Cockpit.Amber
    Tone.REGEN -> Cockpit.Green
    Tone.POWER -> power
}

/** Hız: yay/ibre için 60 fps yumuşatma (spec "sonraki adım" #1). */
@Composable
internal fun animatedSpeed(t: CockpitTelemetry): Float {
    val v by animateFloatAsState(
        t.speedKmh.coerceIn(0f, CockpitMath.MAX_SPEED_KMH),
        spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessLow), label = "cSpeed",
    )
    return v
}

/** Güç oranı (−1…+1); veri yoksa 0. */
@Composable
internal fun animatedPowerRatio(t: CockpitTelemetry): Float {
    val v by animateFloatAsState(
        CockpitMath.powerRatio(t.powerKw) ?: 0f,
        spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessLow), label = "cPower",
    )
    return v
}

internal fun DrawScope.cockpitArc(color: Color, startDeg: Float, sweepDeg: Float, radius: Float, stroke: Float, alpha: Float = 1f) {
    if (sweepDeg <= 0.3f) return
    drawArc(
        color, startDeg, sweepDeg, false,
        Offset(center.x - radius, center.y - radius), Size(radius * 2, radius * 2),
        alpha = alpha, style = Stroke(stroke, cap = StrokeCap.Round),
    )
}

private fun DrawScope.tickAt(color: Color, deg: Float, r1: Float, r2: Float, width: Float) {
    val a = Math.toRadians(deg.toDouble())
    drawLine(
        color,
        Offset(center.x + (cos(a) * r1).toFloat(), center.y + (sin(a) * r1).toFloat()),
        Offset(center.x + (cos(a) * r2).toFloat(), center.y + (sin(a) * r2).toFloat()),
        width, StrokeCap.Round,
    )
}

private fun mono(size: TextUnit, color: Color, weight: FontWeight = FontWeight.Bold) =
    TextStyle(fontFamily = FontFamily.Monospace, fontWeight = weight, fontSize = size, color = color, fontFeatureSettings = "tnum")

/** DEMO kaynağında açık işaret: değerler gizlenir, yalnız GPS hızı gerçektir. */
@Composable
private fun DesignScope.DemoMark(t: CockpitTelemetry, x: Int = 40, y: Int = 28) {
    val cc = LocalCockpitColors.current
    if (!t.isDemo) return
    Text(
        "DEMO · ARAÇ VERİSİ YOK",
        style = eyebrow(20.su, cc.Amber), maxLines = 1,
        modifier = Modifier.at(x, y, 520, 34),
    )
}

/** Yuvarlak hız sınırı rozeti (beyaz zemin, kırmızı halka). */
@Composable
private fun DesignScope.LimitBadge(limit: Int, sizeU: Int, over: Boolean) {
    val cc = LocalCockpitColors.current
    Box(
        Modifier.size(sizeU.u).clip(CircleShape).background(Color.White)
            .border((sizeU * 0.09f).u, if (over) cc.Red else Color(0xFFE5242B), CircleShape),
        contentAlignment = Alignment.Center,
    ) { Text("$limit", style = textStyle((sizeU * 0.38f).su, FontWeight.Bold, Color.Black), maxLines = 1) }
}

@Composable
internal fun DesignScope.CockpitClusterDesign(design: ClusterDesign, t: CockpitTelemetry) {
    val cc = LocalCockpitColors.current
    Box(Modifier.at(0, 0, 1920, 720).background(cc.Bg))
    when (design) {
        ClusterDesign.PRECISION_MINIMAL -> PrecisionMinimal(t)
        ClusterDesign.DUAL_CHRONO -> DualChrono(t)
        ClusterDesign.PERFORMANCE_GT -> PerformanceGt(t)
        ClusterDesign.EV_FLOW -> EvFlow(t)
        ClusterDesign.NAV_CENTRIC -> NavCentric(t)
        ClusterDesign.RETRO_DIGITAL -> RetroDigital(t)
        ClusterDesign.OVERLAND -> Overland(t)
        else -> Unit
    }
    DemoMark(t)
}

// ---------------------------------------------------------------- 1 · Precision Minimal

@Composable
private fun DesignScope.PrecisionMinimal(t: CockpitTelemetry) {
    val cc = LocalCockpitColors.current
    val speed = animatedSpeed(t)
    val over = CockpitMath.isOverLimit(t.speedKmh, t.speedLimitKmh)
    val accent = if (over) cc.Red else cc.Blue
    Canvas(Modifier.at(630, 30, 660, 660)) {
        val stroke = 18f * k
        val r = size.minDimension / 2f - stroke
        cockpitArc(cc.Track, 135f, 270f, r, stroke)
        cockpitArc(accent, 135f, 270f * CockpitMath.speedRatio(speed), r, stroke)
        t.speedLimitKmh?.let { lim ->
            tickAt(cc.Amber, 135f + 270f * CockpitMath.speedRatio(lim.toFloat()), r - stroke * 1.4f, r + stroke * 1.4f, 5f * k)
        }
    }
    Column(Modifier.at(630, 170, 660, 400), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(CockpitMath.speedText(speed), style = displayNumber(200.su, FontWeight.Light, if (over) cc.Red else cc.Text), maxLines = 1)
        Text("KM/S · ${CockpitMath.gearLabel(t.gear)}", style = textStyle(30.su, FontWeight.SemiBold, cc.Muted), maxLines = 1)
        Spacer(Modifier.height(12.u))
        Text(
            if (t.rangeKm != null) "${CockpitMath.rangeText(t.rangeKm)} menzil" else "Menzil —",
            style = textStyle(28.su, FontWeight.SemiBold, cockpitColor(CockpitMath.rangeTone(t.rangeKm, t.socPercent), normal = cc.Green)),
            maxLines = 1,
        )
    }
    // Sol: hız sınırı rozeti (biliniyorsa)
    t.speedLimitKmh?.let { lim ->
        Box(Modifier.at(300, 270, 180, 180), contentAlignment = Alignment.Center) { LimitBadge(lim, 150, over) }
    }
    // Sağ: sıradaki manevra (rota varsa)
    t.instruction?.let { ins ->
        Column(Modifier.at(1400, 220, 400, 300), horizontalAlignment = Alignment.CenterHorizontally) {
            TurnGlyph(ins.maneuver, cc.Blue, Modifier.size(120.u))
            Text(distanceText(ins.distanceMeters), style = displayNumber(56.su, FontWeight.SemiBold, cc.Text), maxLines = 1)
            if (ins.street.isNotBlank()) {
                Text(ins.street, style = textStyle(24.su, FontWeight.Medium, cc.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// ---------------------------------------------------------------- 2 · Dual Chrono

/** Çift yönlü güç yayı: −1…0 ilk 1/3, 0…+1 kalan 2/3 (rejen kısa, güç uzun). */
private const val CHRONO_ZERO = 1f / 3f

private fun chronoFrac(r: Float): Float =
    if (r < 0f) CHRONO_ZERO * (1f + r.coerceAtLeast(-1f)) else CHRONO_ZERO + (1f - CHRONO_ZERO) * r.coerceAtMost(1f)

@Composable
private fun DesignScope.DualChrono(t: CockpitTelemetry) {
    val cc = LocalCockpitColors.current
    val speed = animatedSpeed(t)
    val power = animatedPowerRatio(t)
    val over = CockpitMath.isOverLimit(t.speedKmh, t.speedLimitKmh)
    // Sol: hız
    Canvas(Modifier.at(120, 70, 580, 580)) {
        val stroke = 16f * k
        val r = size.minDimension / 2f - stroke
        cockpitArc(cc.Track, 135f, 270f, r, stroke)
        cockpitArc(if (over) cc.Red else cc.Blue, 135f, 270f * CockpitMath.speedRatio(speed), r, stroke)
        for (i in 0..10) tickAt(if (i % 2 == 0) cc.Muted else cc.Track, 135f + 27f * i, r - 30f * k, r - (if (i % 2 == 0) 52f else 42f) * k, 3f * k)
    }
    Column(Modifier.at(120, 230, 580, 260), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(CockpitMath.speedText(speed), style = displayNumber(140.su, FontWeight.Light, if (over) cc.Red else cc.Text), maxLines = 1)
        Text("KM/S", style = eyebrow(24.su, cc.Muted))
    }
    // Sağ: güç (RPM yerine)
    Canvas(Modifier.at(1220, 70, 580, 580)) {
        val stroke = 16f * k
        val r = size.minDimension / 2f - stroke
        cockpitArc(cc.Track, 135f, 270f, r, stroke)
        val zero = 135f + 270f * CHRONO_ZERO
        tickAt(cc.Muted, zero, r - 30f * k, r - 56f * k, 4f * k)
        if (t.powerKw != null) {
            val at = 135f + 270f * chronoFrac(power)
            if (power >= 0f) cockpitArc(if (power > 0.8f) cc.Red else cc.Text, zero, at - zero, r, stroke)
            else cockpitArc(cc.Green, at, zero - at, r, stroke)
        }
    }
    Column(Modifier.at(1220, 230, 580, 260), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            t.powerKw?.let { "${kotlin.math.round(it).toInt()}" } ?: "—",
            style = displayNumber(140.su, FontWeight.Light, cockpitColor(CockpitMath.powerTone(t.powerKw), power = cc.Text)), maxLines = 1,
        )
        Text(if ((t.powerKw ?: 0f) < 0f) "kW · REJEN" else "kW · GÜÇ", style = eyebrow(24.su, cc.Muted))
    }
    // Orta: vites + navigasyon oku
    Column(
        Modifier.at(760, 150, 400, 420).clip(RoundedCornerShape(40.u)).background(cc.Card).padding(28.u),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        val ins = t.instruction
        if (ins != null) {
            TurnGlyph(ins.maneuver, cc.Blue, Modifier.size(110.u))
            Text(distanceText(ins.distanceMeters), style = displayNumber(52.su, FontWeight.SemiBold, cc.Text), maxLines = 1)
        } else {
            Text("Rota yok", style = textStyle(30.su, FontWeight.Medium, cc.Muted), maxLines = 1)
        }
        Spacer(Modifier.height(18.u))
        Text(CockpitMath.gearLabel(t.gear), style = displayNumber(96.su, FontWeight.SemiBold, cc.Green), maxLines = 1)
        Text(
            "${CockpitMath.socText(t.socPercent)} · ${CockpitMath.rangeText(t.rangeKm)}",
            style = textStyle(24.su, FontWeight.Medium, cockpitColor(CockpitMath.rangeTone(t.rangeKm, t.socPercent), normal = cc.Muted)), maxLines = 1,
        )
    }
}

// ---------------------------------------------------------------- 3 · Performance GT

@Composable
private fun DesignScope.PerformanceGt(t: CockpitTelemetry) {
    val cc = LocalCockpitColors.current
    val speed = animatedSpeed(t)
    val power = animatedPowerRatio(t)
    val over = CockpitMath.isOverLimit(t.speedKmh, t.speedLimitKmh)
    val regen = power < 0f
    val lit = CockpitMath.litSegments(CockpitMath.absRatio(power).takeIf { t.powerKw != null }, 12)
    // Üst: F1 tarzı güç LED barı (devir yerine)
    Row(Modifier.at(260, 60, 1400, 44), horizontalArrangement = Arrangement.spacedBy(10.u)) {
        repeat(12) { i ->
            val c = when {
                i >= lit -> cc.Track
                regen -> cc.Green
                i < 6 -> cc.Green
                i < 9 -> cc.Amber
                else -> cc.Red
            }
            Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(8.u)).background(c))
        }
    }
    Text(
        if (t.powerKw == null) "GÜÇ VERİSİ YOK" else if (regen) "REJEN" else "GÜÇ",
        style = eyebrow(20.su, if (regen) cc.Green else cc.Muted), textAlign = TextAlign.Center,
        modifier = Modifier.at(760, 116, 400, 30),
    )
    // Orta: vites + kalın hız
    Row(Modifier.at(160, 170, 1600, 380), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Text(CockpitMath.gearLabel(t.gear), style = displayNumber(130.su, FontWeight.Black, cc.Amber), maxLines = 1)
        Spacer(Modifier.width(60.u))
        Text(CockpitMath.speedText(speed), style = displayNumber(290.su, FontWeight.Bold, if (over) cc.Red else cc.Text), maxLines = 1)
        Spacer(Modifier.width(30.u))
        Text("KM/S", style = eyebrow(32.su, cc.Muted))
    }
    // Alt: telemetri satırı (G-kuvveti / yağ yerine gerçek EV değerleri)
    Row(Modifier.at(160, 600, 1600, 60), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        Text("GÜÇ ${CockpitMath.kwText(t.powerKw)}", style = textStyle(30.su, FontWeight.SemiBold, cockpitColor(CockpitMath.powerTone(t.powerKw), power = cc.Blue)), maxLines = 1)
        Text("LİMİT ${t.speedLimitKmh ?: "—"}", style = textStyle(30.su, FontWeight.SemiBold, if (over) cc.Red else cc.Muted), maxLines = 1)
        Text(
            "BATARYA ${CockpitMath.socText(t.socPercent)} · ${CockpitMath.rangeText(t.rangeKm)}",
            style = textStyle(30.su, FontWeight.SemiBold, cockpitColor(CockpitMath.rangeTone(t.rangeKm, t.socPercent), normal = cc.Green)), maxLines = 1,
        )
    }
}

// ---------------------------------------------------------------- 4 · EV Flow

@Composable
private fun DesignScope.EvFlow(t: CockpitTelemetry) {
    val cc = LocalCockpitColors.current
    val speed = animatedSpeed(t)
    val power = animatedPowerRatio(t)
    val over = CockpitMath.isOverLimit(t.speedKmh, t.speedLimitKmh)
    val soc = t.socPercent
    val socAnim by animateFloatAsState(soc ?: 0f, spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessLow), label = "evSoc")
    val regen = power < 0f
    Canvas(Modifier.at(610, 20, 700, 680)) {
        val stroke = 22f * k
        val r = size.minDimension / 2f - stroke
        // Sol: güç (+) / rejen (−) — alttan yukarı dolar
        cockpitArc(cc.Track, 130f, 100f, r, stroke)
        if (t.powerKw != null) cockpitArc(if (regen) cc.Green else cc.Blue, 130f, 100f * CockpitMath.absRatio(power), r, stroke)
        // Sağ: batarya % — alttan yukarı dolar
        cockpitArc(cc.Track, -50f, 100f, r, stroke)
        if (soc != null) {
            val c = if (CockpitMath.isLowRange(t.rangeKm, soc)) cc.Amber else cc.Green
            cockpitArc(c, 50f - socAnim, socAnim, r, stroke)
        }
    }
    Column(Modifier.at(610, 170, 700, 400), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            if (t.powerKw == null) "GÜÇ —" else if (regen) "REJEN" else "GÜÇ",
            style = eyebrow(26.su, if (t.powerKw == null) cc.Muted else if (regen) cc.Green else cc.Blue),
        )
        Text(CockpitMath.speedText(speed), style = displayNumber(190.su, FontWeight.Light, if (over) cc.Red else cc.Text), maxLines = 1)
        Text(
            "${CockpitMath.socText(soc)} · ${CockpitMath.rangeText(t.rangeKm)}",
            style = textStyle(30.su, FontWeight.SemiBold, cockpitColor(CockpitMath.rangeTone(t.rangeKm, soc))), maxLines = 1,
        )
        Text("KM/S · ${CockpitMath.gearLabel(t.gear)}", style = eyebrow(22.su, cc.Muted), modifier = Modifier.padding(top = 8.u))
    }
    // Yan değerler
    Column(Modifier.at(160, 260, 400, 200), horizontalAlignment = Alignment.End) {
        Text(CockpitMath.kwText(t.powerKw), style = displayNumber(72.su, FontWeight.SemiBold, cockpitColor(CockpitMath.powerTone(t.powerKw), power = cc.Blue)), maxLines = 1)
        Text("Batarya gücü", style = textStyle(24.su, FontWeight.Medium, cc.Muted), maxLines = 1)
    }
    Column(Modifier.at(1360, 260, 400, 200), horizontalAlignment = Alignment.Start) {
        Text(CockpitMath.socText(soc), style = displayNumber(72.su, FontWeight.SemiBold, cockpitColor(CockpitMath.rangeTone(t.rangeKm, soc), normal = cc.Green)), maxLines = 1)
        Text("Batarya", style = textStyle(24.su, FontWeight.Medium, cc.Muted), maxLines = 1)
    }
}

// ---------------------------------------------------------------- 5 · Nav-Centric Cockpit

@Composable
private fun DesignScope.NavCentric(t: CockpitTelemetry) {
    val cc = LocalCockpitColors.current
    val speed = animatedSpeed(t)
    val over = CockpitMath.isOverLimit(t.speedKmh, t.speedLimitKmh)
    // Sol: hız şeridi (dikey bar + değer)
    Row(Modifier.at(40, 60, 500, 600).clip(RoundedCornerShape(40.u)).background(cc.Card).padding(28.u)) {
        Box(Modifier.width(18.u).fillMaxHeight().clip(RoundedCornerShape(9.u)).background(cc.Track), contentAlignment = Alignment.BottomCenter) {
            Box(
                Modifier.fillMaxWidth().fillMaxHeight(CockpitMath.speedRatio(speed))
                    .clip(RoundedCornerShape(9.u)).background(if (over) cc.Red else cc.Blue),
            )
        }
        Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(CockpitMath.speedText(speed), style = displayNumber(150.su, FontWeight.Light, if (over) cc.Red else cc.Text), maxLines = 1)
            Text("KM/S · ${CockpitMath.gearLabel(t.gear)}", style = eyebrow(24.su, cc.Muted))
            t.speedLimitKmh?.let { Box(Modifier.padding(top = 24.u)) { LimitBadge(it, 100, over) } }
        }
    }
    // Orta: geniş rota kartı
    Column(
        Modifier.at(570, 60, 780, 600).clip(RoundedCornerShape(40.u)).background(cc.NavCard)
            .border(2.u, cc.Blue.copy(alpha = 0.4f), RoundedCornerShape(40.u)).padding(36.u),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        val ins = t.instruction
        if (ins != null) {
            TurnGlyph(ins.maneuver, cc.Blue, Modifier.size(200.u))
            Text(distanceText(ins.distanceMeters), style = displayNumber(96.su, FontWeight.SemiBold, cc.Text), maxLines = 1)
            Text(ins.street.ifBlank { " " }, style = textStyle(34.su, FontWeight.Medium, cc.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (t.eta != null) {
                Text(
                    "Varış ${t.eta}" + (t.remainingKm?.let { " · " + "%.0f km".format(it) } ?: ""),
                    style = textStyle(28.su, FontWeight.Medium, cc.Blue), maxLines = 1, modifier = Modifier.padding(top = 20.u),
                )
            }
        } else {
            TurnGlyph(Maneuver.STRAIGHT, cc.Track, Modifier.size(160.u))
            Text("Rota yok", style = displayNumber(64.su, FontWeight.SemiBold, cc.Text), maxLines = 1)
            Text("Hedefi haritadan ya da telefondan gönderin", style = textStyle(26.su, FontWeight.Medium, cc.Muted), maxLines = 1)
        }
    }
    // Sağ: batarya şeridi
    val lowTone = CockpitMath.rangeTone(t.rangeKm, t.socPercent)
    Row(Modifier.at(1380, 60, 500, 600).clip(RoundedCornerShape(40.u)).background(cc.Card).padding(28.u)) {
        Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(CockpitMath.socText(t.socPercent), style = displayNumber(110.su, FontWeight.SemiBold, cockpitColor(lowTone, normal = cc.Green)), maxLines = 1)
            Text(CockpitMath.rangeText(t.rangeKm), style = textStyle(36.su, FontWeight.SemiBold, cockpitColor(lowTone)), maxLines = 1)
            Text(CockpitMath.kwText(t.powerKw), style = textStyle(28.su, FontWeight.Medium, cockpitColor(CockpitMath.powerTone(t.powerKw), normal = cc.Muted, power = cc.Blue)), maxLines = 1, modifier = Modifier.padding(top = 18.u))
        }
        Box(Modifier.width(18.u).fillMaxHeight().clip(RoundedCornerShape(9.u)).background(cc.Track), contentAlignment = Alignment.BottomCenter) {
            val f = ((t.socPercent ?: 0f) / 100f).coerceIn(0f, 1f)
            if (f > 0f) Box(Modifier.fillMaxWidth().fillMaxHeight(f).clip(RoundedCornerShape(9.u)).background(cockpitColor(lowTone, normal = cc.Green)))
        }
    }
}

// ---------------------------------------------------------------- 6 · Retro Digital 80s

@Composable
private fun DesignScope.RetroDigital(t: CockpitTelemetry) {
    val cc = LocalCockpitColors.current
    val speed = animatedSpeed(t)
    val power = animatedPowerRatio(t)
    val over = CockpitMath.isOverLimit(t.speedKmh, t.speedLimitKmh)
    val regen = power < 0f
    Box(Modifier.at(30, 30, 1860, 660).border(2.u, cc.Cyan.copy(alpha = 0.3f), RoundedCornerShape(16.u)))
    Row(Modifier.at(80, 70, 1760, 50), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(if (t.isDemo) "SYS // DEMO" else "SYS // READY", style = mono(30.su, if (t.isDemo) cc.Amber else cc.Cyan), maxLines = 1)
        Text("GEAR [${CockpitMath.gearLabel(t.gear)}]", style = mono(30.su, cc.Amber), maxLines = 1)
    }
    Row(Modifier.at(80, 170, 1760, 360), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(60.u)) {
        Text(
            CockpitMath.speedText(speed).padStart(3, ' '),
            style = mono(260.su, if (over) cc.Red else cc.Cyan), maxLines = 1,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.u)) {
            Text(
                if (t.powerKw == null) "PWR --" else if (regen) "REGEN ${CockpitMath.kwText(t.powerKw)}" else "PWR ${CockpitMath.kwText(t.powerKw)}",
                style = mono(30.su, if (regen) cc.Green else cc.Amber), maxLines = 1,
            )
            val blocks = CockpitMath.litSegments(CockpitMath.absRatio(power).takeIf { t.powerKw != null }, 10)
            Row(Modifier.fillMaxWidth().height(70.u), horizontalArrangement = Arrangement.spacedBy(10.u)) {
                repeat(10) { idx ->
                    val c = when {
                        idx >= blocks -> Color(0xFF1F2633)
                        regen -> cc.Green
                        idx > 7 -> cc.Red
                        else -> cc.Cyan
                    }
                    Box(Modifier.weight(1f).fillMaxHeight().background(c))
                }
            }
            Text("KM/H", style = mono(26.su, cc.Cyan.copy(alpha = 0.6f), FontWeight.Medium))
        }
    }
    val low = CockpitMath.isLowRange(t.rangeKm, t.socPercent)
    Text(
        "RANGE: ${t.rangeKm?.let { "${it.toInt()} KM" } ?: "--"}  |  BATT: ${t.socPercent?.let { "${it.toInt()}%" } ?: "--"}  |  LIMIT: ${t.speedLimitKmh ?: "--"}",
        style = mono(30.su, if (low) cc.Amber else Color.White, FontWeight.Medium), maxLines = 1,
        modifier = Modifier.at(80, 600, 1760, 50),
    )
}

// ---------------------------------------------------------------- 7 · Overland Telemetry

@Composable
private fun DesignScope.Overland(t: CockpitTelemetry) {
    val cc = LocalCockpitColors.current
    val speed = animatedSpeed(t)
    val over = CockpitMath.isOverLimit(t.speedKmh, t.speedLimitKmh)
    val heading = t.headingDeg
    // 359° → 1° geçişinde pusula uzun yoldan dönmesin: hedef açı en kısa farkla biriktirilir.
    var unwrapped by remember { mutableFloatStateOf(heading ?: 0f) }
    LaunchedEffect(heading) {
        if (heading != null) unwrapped += ((heading - unwrapped) % 360f + 540f) % 360f - 180f
    }
    val headingAnim by animateFloatAsState(unwrapped, spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessLow), label = "ovHdg")
    Column(Modifier.at(80, 150, 560, 420), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(CockpitMath.speedText(speed), style = displayNumber(210.su, FontWeight.Light, if (over) cc.Red else cc.Text), maxLines = 1)
        Text("KM/S · ${CockpitMath.gearLabel(t.gear)}", style = textStyle(30.su, FontWeight.SemiBold, cc.Amber), maxLines = 1)
        t.speedLimitKmh?.let { Text("Sınır $it", style = textStyle(26.su, FontWeight.SemiBold, if (over) cc.Red else cc.Muted), modifier = Modifier.padding(top = 10.u)) }
    }
    // Orta: pusula (GPS rotası; araç dururken yön yok)
    Canvas(Modifier.at(700, 90, 540, 540)) {
        val r = size.minDimension / 2f - 20f * k
        drawCircle(cc.Track, r, style = Stroke(6f * k))
        rotate(-headingAnim) {
            for (i in 0 until 36) {
                val major = i % 9 == 0
                tickAt(if (major) cc.Text else cc.Muted, i * 10f - 90f, r - 8f * k, r - (if (major) 46f else 24f) * k, (if (major) 5f else 2.5f) * k)
            }
            // Kuzey işareti
            tickAt(cc.Red, -90f, r - 50f * k, r - 110f * k, 12f * k)
        }
        // Araç yönü (sabit, yukarı)
        tickAt(if (heading != null) cc.Amber else cc.Muted, -90f, r * 0.15f, r * 0.55f, 14f * k)
    }
    Column(Modifier.at(700, 290, 540, 140), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(CockpitMath.headingText(heading), style = displayNumber(56.su, FontWeight.SemiBold, if (heading != null) cc.Amber else cc.Muted), maxLines = 1)
        Text(if (heading != null) "GPS YÖNÜ" else "YÖN · HAREKETTE", style = eyebrow(20.su, cc.Muted))
    }
    // Sağ: rakım + enerji kartı
    Column(
        Modifier.at(1300, 130, 560, 460).clip(RoundedCornerShape(40.u)).background(cc.Card).padding(horizontal = 40.u, vertical = 32.u),
        verticalArrangement = Arrangement.spacedBy(18.u),
    ) {
        OverlandRow("RAKIM (GPS)", CockpitMath.altitudeText(t.altitudeM), if (t.altitudeM != null) cc.Green else cc.Muted)
        OverlandRow("YÖN", CockpitMath.headingText(heading), if (heading != null) cc.Amber else cc.Muted)
        OverlandRow(
            "BATARYA · MENZİL", "${CockpitMath.socText(t.socPercent)} · ${CockpitMath.rangeText(t.rangeKm)}",
            cockpitColor(CockpitMath.rangeTone(t.rangeKm, t.socPercent), normal = cc.Text),
        )
    }
}

@Composable
private fun DesignScope.OverlandRow(label: String, value: String, color: Color) {
    val cc = LocalCockpitColors.current
    Column {
        Text(label, style = eyebrow(20.su, cc.Muted), maxLines = 1)
        Text(value, style = textStyle(40.su, FontWeight.SemiBold, color), maxLines = 1)
    }
}
