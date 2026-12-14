package com.bivaydi.premium.feature.launcher

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.displayNumber
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.rememberClockText
import com.bivaydi.premium.core.ui.textStyle
import android.os.SystemClock
import com.bivaydi.premium.core.vehicle.hud.AssistLive
import com.bivaydi.premium.core.vehicle.hud.Maneuver
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.feature.launcher.studio.WorkshopClusterDesign
import kotlin.math.cos
import kotlin.math.sin

private const val CW = 1920f
private const val CH = 720f
private const val MAX_SPEED = 200f
private const val POWER_MIN = -100f
private const val POWER_MAX = 160f   // Seal U EV: 160 kW

typealias MapSlot = @Composable (modifier: Modifier, day: Boolean) -> Unit

/**
 * Gösterge (1920×720) tasarımlarının ortak giriş noktası. Hem multimedya ekranındaki önizlemede
 * hem de göstergeye yansıtılan `Presentation` içinde aynı kod çizer.
 */
@Composable
fun ClusterDesignView(
    design: ClusterDesign,
    palette: ApplePalette,
    state: VehicleState,
    nav: NavSummary,
    paintArgb: Int,
    centerMap: Boolean,
    mapSlot: MapSlot,
    modifier: Modifier = Modifier,
) {
    // "Kadran temayı izlesin": kokpit tasarımları da temanın vurgularını alır (palet zaten temalıysa).
    val cockpitColors = androidx.compose.runtime.remember(palette) { CockpitColors.from(palette) }
    val bg = when {
        design.cockpit -> Brush.verticalGradient(listOf(cockpitColors.Bg, cockpitColors.Bg))
        palette.dark -> Brush.verticalGradient(listOf(Color.Black, Color.Black))
        else -> Brush.verticalGradient(listOf(Color(0xFFF5F6F8), Color(0xFFE4E7EC)))
    }
    // Spec tasarımları için ortak gerçek veri modeli (DEMO iken doğrulanmamış değerler null → "—").
    val assist by AssistLive.reading.collectAsState()
    val cockpit = if (design.cockpit) CockpitTelemetry.from(state, nav, assist, SystemClock.elapsedRealtime()) else null
    Box(modifier.background(bg)) {
        DesignCanvas(CW, CH, Modifier.fillMaxSize()) {
            when (design) {
                ClusterDesign.RINGS -> RingsDesign(palette, state, nav, paintArgb, centerMap, mapSlot)
                ClusterDesign.HORIZON -> HorizonDesign(palette, state, nav, mapSlot)
                ClusterDesign.FOCUS -> FocusDesign(palette, state, nav)
                ClusterDesign.FULL_MAP -> FullMapDesign(palette, state, nav, mapSlot)
                ClusterDesign.WORKSHOP -> WorkshopClusterDesign(palette, state, nav, mapSlot)
                else -> androidx.compose.runtime.CompositionLocalProvider(LocalCockpitColors provides cockpitColors) {
                    CockpitClusterDesign(design, cockpit ?: CockpitTelemetry.Empty)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- ortak parçalar

@Composable
private fun animSpeed(state: VehicleState): Float {
    val v by animateFloatAsState(
        state.displaySpeedKmh.coerceIn(0f, MAX_SPEED),
        spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessLow), label = "spd",
    )
    return v
}

@Composable
private fun animPower(state: VehicleState): Float {
    val v by animateFloatAsState(
        (state.trustedPowerKw() ?: 0f).coerceIn(POWER_MIN, POWER_MAX),
        spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessLow), label = "pwr",
    )
    return v
}

private fun DrawScope.ring(
    radius: Float, stroke: Float, color: Brush, startDeg: Float, sweepDeg: Float, glow: Boolean = false,
) {
    if (sweepDeg <= 0.3f) return
    val tl = Offset(center.x - radius, center.y - radius)
    val sz = Size(radius * 2, radius * 2)
    if (glow) drawArc(color, startDeg, sweepDeg, false, tl, sz, alpha = 0.28f, style = Stroke(stroke * 2.2f, cap = StrokeCap.Round))
    drawArc(color, startDeg, sweepDeg, false, tl, sz, style = Stroke(stroke, cap = StrokeCap.Round))
}

private fun DrawScope.track(radius: Float, stroke: Float, color: Color, startDeg: Float, sweepDeg: Float) {
    drawArc(
        color, startDeg, sweepDeg, false, Offset(center.x - radius, center.y - radius), Size(radius * 2, radius * 2),
        style = Stroke(stroke, cap = StrokeCap.Round),
    )
}

/** Vektörel manevra oku (beyaz/renkli). */
@Composable
fun TurnGlyph(m: Maneuver, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val sw = size.minDimension * 0.12f
        val deg = when (m) {
            Maneuver.LEFT -> -90f; Maneuver.RIGHT -> 90f
            Maneuver.SLIGHT_LEFT -> -45f; Maneuver.SLIGHT_RIGHT -> 45f
            Maneuver.SHARP_LEFT -> -135f; Maneuver.SHARP_RIGHT -> 135f
            Maneuver.ROUNDABOUT -> 90f
            else -> 0f
        }
        if (m == Maneuver.ARRIVE) {
            drawCircle(color, size.minDimension * 0.32f, style = Stroke(sw))
            drawCircle(color, size.minDimension * 0.12f)
            return@Canvas
        }
        if (m == Maneuver.UTURN) {
            val p = Path().apply {
                moveTo(size.width * 0.66f, size.height * 0.95f)
                lineTo(size.width * 0.66f, size.height * 0.40f)
                cubicTo(size.width * 0.66f, size.height * 0.05f, size.width * 0.28f, size.height * 0.05f, size.width * 0.28f, size.height * 0.40f)
                lineTo(size.width * 0.28f, size.height * 0.62f)
            }
            drawPath(p, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            val h = Path().apply {
                moveTo(size.width * 0.28f, size.height * 0.86f)
                lineTo(size.width * 0.12f, size.height * 0.60f)
                lineTo(size.width * 0.44f, size.height * 0.60f)
                close()
            }
            drawPath(h, color)
            return@Canvas
        }
        val cx = size.width * 0.42f
        val bendY = size.height * 0.48f
        val rad = Math.toRadians(deg.toDouble())
        val len = size.minDimension * 0.36f
        val end = Offset(cx + (sin(rad) * len).toFloat(), bendY - (cos(rad) * len).toFloat())
        val p = Path().apply {
            moveTo(cx, size.height * 0.96f)
            lineTo(cx, bendY)
            quadraticBezierTo(cx, bendY - len * 0.5f, end.x - (sin(rad) * len * 0.25).toFloat(), end.y + (cos(rad) * len * 0.25).toFloat())
            lineTo(end.x, end.y)
        }
        drawPath(p, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        rotate(deg, pivot = end) {
            val head = Path().apply {
                moveTo(end.x, end.y - sw * 1.7f)
                lineTo(end.x + sw * 1.6f, end.y + sw * 0.5f)
                lineTo(end.x - sw * 1.6f, end.y + sw * 0.5f)
                close()
            }
            drawPath(head, color)
        }
    }
}

/** Düşük batarya eşiği (%): altında halka/menzil AccentWarning (turuncu). */
private const val LOW_SOC = 20f

/** Batarya halkası rengi: iyi = yeşil, düşük = turuncu (spec renk anlamı). */
private fun socTint(p: ApplePalette, soc: Float?): Color = if (soc != null && soc < LOW_SOC) p.orange else p.green

/** Menzil metni rengi: düşükse turuncu, değilse verilen renk. */
private fun rangeTint(p: ApplePalette, soc: Float?, normal: Color): Color = if (soc != null && soc < LOW_SOC) p.orange else normal

fun distanceText(m: Int): String = if (m >= 1000) "%.1f km".format(m / 1000f).replace('.', ',') else "${(m + 5) / 10 * 10} m"

@Composable
private fun DesignScope.Prnd(palette: ApplePalette, state: VehicleState, x: Int, y: Int, w: Int, size: Int) {
    val gear = if (state.isDemo) Gear.UNKNOWN else state.snapshot.gear
    Row(Modifier.at(x, y, w, size + 10), horizontalArrangement = Arrangement.Center) {
        listOf(Gear.P, Gear.R, Gear.N, Gear.D).forEach { g ->
            Text(
                g.name,
                style = textStyle(size.su, FontWeight.SemiBold, if (g == gear) palette.label else palette.tertiaryLabel),
                modifier = Modifier.padding(horizontal = (size * 0.45f).u),
            )
        }
    }
}

// ---------------------------------------------------------------- A · Halkalar

@Composable
private fun DesignScope.RingsDesign(
    p: ApplePalette, state: VehicleState, nav: NavSummary, paintArgb: Int, centerMap: Boolean, mapSlot: MapSlot,
) {
    val speed = animSpeed(state)
    val power = animPower(state)
    val trusted = state.trustedPowerKw()
    val soc = state.snapshot.socPercent?.takeIf { !state.isDemo }
    val clock = rememberClockText()
    if (p.dark) {
        Box(Modifier.at(0, 0, 1920, 720).background(Brush.radialGradient(listOf(p.blue.copy(alpha = 0.16f), Color.Transparent), center = Offset(960f * k, 860f * k), radius = 900f * k)))
    }
    // Sol: hız
    Canvas(Modifier.at(110, 70, 580, 580)) {
        val r = size.minDimension / 2f - 30f * k
        track(r, 22f * k, p.fill, 135f, 270f)
        ring(r, 22f * k, Brush.sweepGradient(listOf(p.blue, p.teal, p.blue)), 135f, 270f * speed / MAX_SPEED, glow = p.dark)
        for (i in 0..20) {
            val a = Math.toRadians((135 + 270.0 * i / 20))
            val major = i % 4 == 0
            val r1 = r - 26f * k
            val r2 = r - (if (major) 46f else 36f) * k
            drawLine(
                if (major) p.secondaryLabel else p.tertiaryLabel,
                Offset(center.x + (cos(a) * r1).toFloat(), center.y + (sin(a) * r1).toFloat()),
                Offset(center.x + (cos(a) * r2).toFloat(), center.y + (sin(a) * r2).toFloat()),
                (if (major) 3f else 2f) * k, StrokeCap.Round,
            )
        }
    }
    Column(Modifier.at(110, 230, 580, 260), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("${speed.toInt()}", style = displayNumber(168.su, FontWeight.Light, p.label))
        Text("KM/S", style = eyebrow(22.su, p.secondaryLabel))
        nav.speedLimit?.let { Text("Sınır $it", style = textStyle(20.su, FontWeight.SemiBold, if (speed > it * 1.05f) p.red else p.secondaryLabel)) }
        nav.cameraAheadM?.let { Text("HIZ KAMERASI · $it m", style = eyebrow(20.su, p.orange), maxLines = 1) }
    }
    // Sağ: güç + batarya
    Canvas(Modifier.at(1230, 70, 580, 580)) {
        val r = size.minDimension / 2f - 30f * k
        track(r, 22f * k, p.fill, 135f, 270f)
        val zero = 135f + 270f * (-POWER_MIN) / (POWER_MAX - POWER_MIN)
        val at = 135f + 270f * (power - POWER_MIN) / (POWER_MAX - POWER_MIN)
        if (trusted != null) {
            if (power >= 0) ring(r, 22f * k, Brush.linearGradient(listOf(p.indigo, p.purple)), zero, at - zero, glow = p.dark)
            else ring(r, 22f * k, Brush.linearGradient(listOf(p.green, p.teal)), at, zero - at, glow = p.dark)
        }
        val r2 = r - 54f * k
        track(r2, 12f * k, p.fill, 0f, 360f)
        if (soc != null) ring(r2, 12f * k, Brush.linearGradient(listOf(socTint(p, soc), socTint(p, soc))), -90f, 360f * soc / 100f)
    }
    Column(Modifier.at(1230, 220, 580, 260), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(soc?.let { "${it.toInt()}%" } ?: "—", style = displayNumber(92.su, FontWeight.SemiBold, p.label))
        Text(state.snapshot.rangeKm?.takeIf { !state.isDemo }?.let { "${it.toInt()} km menzil" } ?: "Menzil verisi yok", style = textStyle(26.su, FontWeight.Medium, rangeTint(p, soc, p.secondaryLabel)), maxLines = 1)
        Text(trusted?.let { "%.0f kW".format(it) } ?: "— kW", style = textStyle(24.su, FontWeight.SemiBold, if ((trusted ?: 0f) < 0) p.green else p.purple), modifier = Modifier.padding(top = 14.u))
    }
    // Üst orta: navigasyon kapsülü
    nav.instruction?.let { ins ->
        Row(
            Modifier.at(740, 40, 440, 82).appleMaterial(p, 41.u).padding(horizontal = 24.u),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.u),
        ) {
            Box(Modifier.size(58.u).clip(RoundedCornerShape(16.u)).background(p.blue), contentAlignment = Alignment.Center) {
                TurnGlyph(ins.maneuver, Color.White, Modifier.size(40.u))
            }
            Column {
                Text(distanceText(ins.distanceMeters), style = textStyle(30.su, FontWeight.SemiBold, p.label), maxLines = 1)
                if (ins.street.isNotBlank()) {
                    Text(ins.street, style = textStyle(20.su, FontWeight.Medium, p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    // Orta: araç ya da harita
    if (centerMap) {
        Box(Modifier.at(720, 140, 480, 400).clip(RoundedCornerShape(40.u))) { mapSlot(Modifier.fillMaxSize(), !p.dark) }
    } else {
        Box(Modifier.at(720, 140, 480, 270).clip(RoundedCornerShape(40.u))) { mapSlot(Modifier.fillMaxSize(), !p.dark) }
        Row(Modifier.at(700, 420, 520, 90), horizontalArrangement = Arrangement.SpaceAround) {
            Stat(p, "KALAN", nav.remainingKm?.let { "%.1f km".format(it).replace('.', ',') } ?: "—")
            Stat(p, "VARIŞ", nav.eta ?: "—")
            Stat(p, "SÜRE", nav.remainingMin?.let { "$it dk" } ?: "—")
        }
    }
    Prnd(p, state, 660, 630, 600, 34)
    Text(clock, style = textStyle(26.su, FontWeight.Medium, p.secondaryLabel), modifier = Modifier.offset(120.u, 652.u))
}

@Composable
private fun DesignScope.Stat(p: ApplePalette, label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = eyebrow(20.su, p.secondaryLabel), maxLines = 1)
        Text(value, style = textStyle(30.su, FontWeight.SemiBold, p.label), maxLines = 1)
    }
}

// ---------------------------------------------------------------- B · Ufuk Çizgisi

@Composable
private fun DesignScope.HorizonDesign(p: ApplePalette, state: VehicleState, nav: NavSummary, mapSlot: MapSlot) {
    val speed = animSpeed(state)
    val soc = state.snapshot.socPercent?.takeIf { !state.isDemo }
    Box(Modifier.at(60, 60, 560, 600).clip(RoundedCornerShape(40.u))) {
        mapSlot(Modifier.fillMaxSize(), !p.dark)
        if (nav.eta != null) {
            Text(
                "Varış ${nav.eta} · ${nav.remainingKm?.let { "%.0f km".format(it) } ?: ""}",
                style = textStyle(20.su, FontWeight.SemiBold, p.label), maxLines = 1,
                modifier = Modifier.align(Alignment.BottomStart).padding(20.u).appleMaterial(p, 22.u).padding(horizontal = 18.u, vertical = 10.u),
            )
        }
    }
    Column(Modifier.at(640, 60, 640, 380), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("${speed.toInt()}", style = displayNumber(300.su, FontWeight.ExtraLight, p.label))
        Text(
            "KM/S" + (nav.speedLimit?.let { " · SINIR $it" } ?: "") + (nav.cameraAheadM?.let { " · KAMERA $it M" } ?: ""),
            style = eyebrow(22.su, if (nav.speedLimit != null && speed > nav.speedLimit * 1.05f) p.red else p.secondaryLabel),
        )
    }
    // yatay ölçek
    Canvas(Modifier.at(660, 470, 600, 70)) {
        val y = 34f * k
        drawLine(p.fill, Offset(0f, y), Offset(size.width, y), 2f * k)
        val frac = (speed / MAX_SPEED).coerceIn(0f, 1f)
        if (p.dark) drawLine(p.blue.copy(alpha = 0.35f), Offset(0f, y), Offset(size.width * frac, y), 22f * k, StrokeCap.Round)
        drawLine(Brush.horizontalGradient(listOf(p.blue, p.teal), 0f, size.width * frac.coerceAtLeast(0.01f)), Offset(0f, y), Offset(size.width * frac, y), 8f * k, StrokeCap.Round)
        nav.speedLimit?.let { lim ->
            val x = size.width * (lim / MAX_SPEED).coerceIn(0f, 1f)
            drawLine(p.orange, Offset(x, y - 14f * k), Offset(x, y + 14f * k), 3f * k, StrokeCap.Round)
        }
    }
    Row(Modifier.at(660, 524, 600, 26), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf(0, 40, 80, 120, 160, 200).forEach { Text("$it", style = textStyle(18.su, FontWeight.Medium, p.secondaryLabel)) }
    }
    Prnd(p, state, 660, 600, 600, 30)
    // sağ üst: manevra
    Column(Modifier.at(1310, 60, 550, 340).appleMaterial(p, 40.u).padding(horizontal = 40.u, vertical = 32.u)) {
        val ins = nav.instruction
        if (ins != null) {
            Box(Modifier.size(110.u).clip(RoundedCornerShape(28.u)).background(p.blue), contentAlignment = Alignment.Center) {
                TurnGlyph(ins.maneuver, Color.White, Modifier.size(76.u))
            }
            Text(distanceText(ins.distanceMeters), style = displayNumber(78.su, FontWeight.SemiBold, p.label))
            Text(ins.street.ifBlank { " " }, style = textStyle(28.su, FontWeight.Medium, p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else {
            Text("Rota yok", style = displayNumber(56.su, FontWeight.SemiBold, p.label))
            Text("Hedefi haritadan ya da telefondan gönderin", style = textStyle(24.su, FontWeight.Medium, p.secondaryLabel))
        }
    }
    // sağ alt: batarya
    Row(
        Modifier.at(1310, 424, 550, 236).appleMaterial(p, 40.u).padding(horizontal = 40.u),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(34.u),
    ) {
        Canvas(Modifier.size(150.u)) {
            val r = size.minDimension / 2f - 10f * k
            track(r, 16f * k, p.fill, 0f, 360f)
            if (soc != null) ring(r, 16f * k, Brush.linearGradient(listOf(socTint(p, soc), socTint(p, soc))), -90f, 360f * soc / 100f)
        }
        Column {
            Text(soc?.let { "${it.toInt()}%" } ?: "—", style = displayNumber(64.su, FontWeight.SemiBold, p.label))
            Text(
                state.snapshot.rangeKm?.takeIf { !state.isDemo }?.let { "${it.toInt()} km menzil" } ?: "Menzil verisi yok",
                style = textStyle(24.su, FontWeight.Medium, rangeTint(p, soc, p.secondaryLabel)), maxLines = 1,
            )
        }
    }
}

// ---------------------------------------------------------------- C · Odak

@Composable
private fun DesignScope.FocusDesign(p: ApplePalette, state: VehicleState, nav: NavSummary) {
    val speed = animSpeed(state)
    val power = animPower(state)
    val trusted = state.trustedPowerKw()
    val soc = state.snapshot.socPercent?.takeIf { !state.isDemo }
    if (p.dark) Box(Modifier.at(0, 0, 1920, 720).background(Brush.radialGradient(listOf(p.indigo.copy(alpha = 0.14f), Color.Transparent), center = Offset(960f * k, 360f * k), radius = 700f * k)))
    Column(Modifier.at(120, 140, 600, 460)) {
        Text("SONRAKİ", style = eyebrow(20.su, p.secondaryLabel))
        val ins = nav.instruction
        Row(Modifier.padding(top = 20.u), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(26.u)) {
            Box(
                Modifier.size(120.u).clip(RoundedCornerShape(32.u)).background(if (ins != null) p.blue else p.surfaceElevated),
                contentAlignment = Alignment.Center,
            ) { TurnGlyph(ins?.maneuver ?: Maneuver.STRAIGHT, if (ins != null) Color.White else p.tertiaryLabel, Modifier.size(78.u)) }
            Column {
                if (ins != null) {
                    Text(distanceText(ins.distanceMeters), style = displayNumber(68.su, FontWeight.SemiBold, p.label), maxLines = 1)
                    Text(ins.street.ifBlank { " " }, style = textStyle(26.su, FontWeight.Medium, p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else {
                    Text("Rota yok", style = textStyle(40.su, FontWeight.SemiBold, p.label), maxLines = 1)
                    Text("Hedefi haritadan seçin", style = textStyle(26.su, FontWeight.Medium, p.secondaryLabel), maxLines = 1)
                }
            }
        }
        if (nav.eta != null) {
            Text(
                "Varış ${nav.eta} · ${nav.remainingKm?.let { "%.0f km".format(it) } ?: "—"} · ${nav.remainingMin ?: "—"} dk",
                style = textStyle(24.su, FontWeight.Medium, p.secondaryLabel), modifier = Modifier.padding(top = 56.u),
            )
        }
    }
    Column(Modifier.at(760, 160, 400, 420), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("${speed.toInt()}", style = displayNumber(190.su, FontWeight.Medium, p.label))
        Text("KM/S", style = eyebrow(22.su, p.secondaryLabel))
        Box(Modifier.padding(top = 40.u).width(220.u).height(6.u).clip(RoundedCornerShape(3.u)).background(p.fill)) {
            val f = if (trusted == null) 0f else (kotlin.math.abs(power) / POWER_MAX).coerceIn(0f, 1f)
            Box(Modifier.width((220 * f).u).height(6.u).clip(RoundedCornerShape(3.u)).background(if (power < 0) p.green else p.purple))
        }
        Text(trusted?.let { "%.0f kW".format(it) } ?: "— kW", style = textStyle(20.su, FontWeight.Medium, p.secondaryLabel), modifier = Modifier.padding(top = 12.u))
    }
    Canvas(Modifier.at(1390, 130, 300, 300)) {
        val st = socTint(p, soc)
        track(130f * k, 30f * k, st.copy(alpha = 0.16f), 0f, 360f)
        if (soc != null) ring(130f * k, 30f * k, Brush.linearGradient(listOf(st, st)), -90f, 360f * soc / 100f)
        track(92f * k, 30f * k, p.teal.copy(alpha = 0.16f), 0f, 360f)
        val speedFrac = (speed / MAX_SPEED).coerceIn(0f, 1f)
        ring(92f * k, 30f * k, Brush.linearGradient(listOf(p.teal, p.teal)), -90f, 360f * speedFrac)
    }
    Column(Modifier.at(1340, 460, 400, 120), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            listOfNotNull(soc?.let { "${it.toInt()}%" }, state.snapshot.rangeKm?.takeIf { !state.isDemo }?.let { "${it.toInt()} km" }).joinToString(" · ").ifBlank { "—" },
            style = textStyle(40.su, FontWeight.SemiBold, rangeTint(p, soc, p.label)), maxLines = 1,
        )
        Text("Batarya · Hız", style = textStyle(20.su, FontWeight.Medium, p.secondaryLabel))
    }
    Prnd(p, state, 660, 640, 600, 28)
}

// ---------------------------------------------------------------- D · Tam Ekran Harita

@Composable
private fun DesignScope.FullMapDesign(p: ApplePalette, state: VehicleState, nav: NavSummary, mapSlot: MapSlot) {
    val speed = animSpeed(state)
    val soc = state.snapshot.socPercent?.takeIf { !state.isDemo }
    Box(Modifier.at(0, 0, 1920, 720)) { mapSlot(Modifier.fillMaxSize(), !p.dark) }
    // Sol üst: hız (her zaman görünür)
    Row(
        Modifier.offset(40.u, 40.u).appleMaterial(p, 44.u).padding(horizontal = 34.u, vertical = 18.u),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.u),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${speed.toInt()}", style = displayNumber(110.su, FontWeight.Light, p.label))
            Text("KM/S", style = eyebrow(20.su, p.secondaryLabel))
            nav.cameraAheadM?.let { Text("KAMERA $it m", style = eyebrow(20.su, p.orange), maxLines = 1) }
        }
        nav.speedLimit?.let { lim ->
            Box(Modifier.size(84.u).clip(RoundedCornerShape(42.u)).background(Color.White), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) { drawCircle(Color(0xFFE5242B), size.minDimension / 2f - 6f * k, style = Stroke(10f * k)) }
                Text("$lim", style = textStyle(30.su, FontWeight.Bold, Color.Black))
            }
        }
    }
    // Sağ üst: menzil + batarya (her zaman görünür)
    Row(
        Modifier.align(Alignment.TopEnd).offset((-40).u, 40.u).appleMaterial(p, 44.u).padding(horizontal = 34.u, vertical = 22.u),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.u),
    ) {
        Canvas(Modifier.size(96.u)) {
            val r = size.minDimension / 2f - 8f * k
            track(r, 12f * k, p.fill, 0f, 360f)
            if (soc != null) ring(r, 12f * k, Brush.linearGradient(listOf(socTint(p, soc), socTint(p, soc))), -90f, 360f * soc / 100f)
        }
        Column {
            Text(
                state.snapshot.rangeKm?.takeIf { !state.isDemo }?.let { "${it.toInt()} km" } ?: "— km",
                style = displayNumber(58.su, FontWeight.SemiBold, rangeTint(p, soc, p.label)), maxLines = 1,
            )
            Text(soc?.let { "${it.toInt()}% batarya" } ?: "Batarya verisi yok", style = textStyle(20.su, FontWeight.Medium, p.secondaryLabel))
        }
    }
    // Alt orta: manevra + varış
    nav.instruction?.let { ins ->
        Row(
            Modifier.align(Alignment.BottomCenter).offset(y = (-36).u).appleMaterial(p, 44.u).padding(horizontal = 30.u, vertical = 18.u),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.u),
        ) {
            Box(Modifier.size(76.u).clip(RoundedCornerShape(20.u)).background(p.blue), contentAlignment = Alignment.Center) {
                TurnGlyph(ins.maneuver, Color.White, Modifier.size(52.u))
            }
            Column {
                Text(distanceText(ins.distanceMeters), style = displayNumber(46.su, FontWeight.SemiBold, p.label))
                if (ins.street.isNotBlank()) {
                    Text(ins.street, style = textStyle(22.su, FontWeight.Medium, p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (nav.eta != null) {
                Box(Modifier.width(1.u).height(70.u).background(p.separator))
                Column {
                    Text(nav.eta, style = textStyle(34.su, FontWeight.SemiBold, p.label))
                    Text("${nav.remainingKm?.let { "%.0f km".format(it) } ?: "—"} · ${nav.remainingMin ?: "—"} dk", style = textStyle(22.su, FontWeight.Medium, p.secondaryLabel), maxLines = 1)
                }
            }
        }
    }
}

@Suppress("unused")
private val Dp.half get() = this / 2
