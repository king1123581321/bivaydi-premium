package com.bivaydi.premium.feature.launcher

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.DemoBadge
import com.bivaydi.premium.core.ui.DiLinkColors
import com.bivaydi.premium.core.ui.TabularDigits
import com.bivaydi.premium.core.ui.liquidGlass
import com.bivaydi.premium.core.ui.rememberClockText
import com.bivaydi.premium.core.vehicle.hud.HudInstruction
import com.bivaydi.premium.core.vehicle.hud.Maneuver
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.TurnSignal
import com.bivaydi.premium.core.vehicle.model.VehicleState
import kotlin.math.cos
import kotlin.math.sin

private const val START_DEG = 135f
private const val SWEEP_DEG = 270f
private const val POWER_MIN = -120f   // rejenerasyon
private const val POWER_MAX = 400f    // Seal AWD tepe gücü ~390 kW
private val Cyan = Color(0xFF64D2FF)
private val NeonBlue = Color(0xFF0A84FF)
private val Regen = Color(0xFF30D158)

/** Ekranda gösterilen güç; yalnızca doğrulanmış kaynaktan (DEMO değilse) gelir. */
private fun VehicleState.trustedPowerKw(): Float? = snapshot.powerKw?.takeIf { !isDemo }

/** Şarj algısı: P'de ve negatif (araca giren) güç. */
fun VehicleState.isCharging(): Boolean =
    snapshot.gear == Gear.P && (snapshot.powerKw ?: 0f) < -0.5f

/**
 * 270° çift katmanlı neon-cam kadran: dış halka hız, iç halka kW güç/rejenerasyon.
 * Her iki değer `animateFloatAsState` (yay fiziği) ile akar; hassas derece çizgileri + etiketler.
 */
@Composable
fun DualNeonGauge(
    speedKmh: Float,
    powerKw: Float?,
    modifier: Modifier = Modifier,
    maxSpeed: Float = 240f,
) {
    val speed by animateFloatAsState(
        speedKmh.coerceIn(0f, maxSpeed), spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessLow), label = "speed",
    )
    val power by animateFloatAsState(
        (powerKw ?: 0f).coerceIn(POWER_MIN, POWER_MAX), spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessLow), label = "power",
    )
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(color = DiLinkColors.TextSecondary, fontSize = 12.sp, fontFeatureSettings = "tnum")

    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val d = size.minDimension
            val outerStroke = d * 0.052f
            val innerStroke = d * 0.030f
            val outerInset = d * 0.10f
            val innerInset = d * 0.215f

            // zemin camı
            drawCircle(
                Brush.radialGradient(listOf(Color(0xFF0F1624), Color(0xFF05080E)), center, d / 2f),
                radius = d / 2f - outerInset * 0.45f,
            )
            drawCircle(Color.White.copy(alpha = 0.07f), d / 2f - outerInset * 0.45f, style = Stroke(1.dp.toPx()))

            // dış halka: hız
            arc(d, outerInset, outerStroke, Color.White.copy(alpha = 0.06f), START_DEG, SWEEP_DEG)
            val speedSweep = SWEEP_DEG * speed / maxSpeed
            neonArc(d, outerInset, outerStroke, NeonBlue, Cyan, START_DEG, speedSweep)

            // iç halka: güç (+) / rejenerasyon (−)
            arc(d, innerInset, innerStroke, Color.White.copy(alpha = 0.05f), START_DEG, SWEEP_DEG)
            val zeroDeg = START_DEG + SWEEP_DEG * (-POWER_MIN) / (POWER_MAX - POWER_MIN)
            val powerDeg = START_DEG + SWEEP_DEG * (power - POWER_MIN) / (POWER_MAX - POWER_MIN)
            if (powerKw != null) {
                if (power >= 0f) neonArc(d, innerInset, innerStroke, Color(0xFF5E5CE6), Color(0xFFBF5AF2), zeroDeg, powerDeg - zeroDeg)
                else neonArc(d, innerInset, innerStroke, Regen, Color(0xFFA4F5B8), powerDeg, zeroDeg - powerDeg)
            }
            // sıfır işareti
            tick(d, innerInset - innerStroke, zeroDeg, d * 0.035f, Color.White.copy(alpha = 0.6f), 1.5.dp.toPx())

            // hassas derece çizgileri + etiketler
            val minorStep = 10f
            var v = 0f
            while (v <= maxSpeed + 0.1f) {
                val deg = START_DEG + SWEEP_DEG * v / maxSpeed
                val major = (v % 40f) == 0f
                val lit = v <= speed
                tick(
                    d, outerInset - outerStroke * 0.9f, deg,
                    if (major) d * 0.045f else d * 0.022f,
                    if (lit) Cyan.copy(alpha = 0.9f) else Color.White.copy(alpha = if (major) 0.45f else 0.18f),
                    if (major) 2.dp.toPx() else 1.dp.toPx(),
                )
                if (major) {
                    val r = d / 2f - outerInset - d * 0.085f
                    val rad = Math.toRadians(deg.toDouble())
                    val layout = measurer.measure(v.toInt().toString(), labelStyle)
                    val p = Offset(
                        center.x + (cos(rad) * r).toFloat() - layout.size.width / 2f,
                        center.y + (sin(rad) * r).toFloat() - layout.size.height / 2f,
                    )
                    drawText(layout, topLeft = p)
                }
                v += minorStep
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(speed.toInt().toString(), style = TabularDigits, fontSize = 76.sp, color = DiLinkColors.TextPrimary)
            Text("km/s", fontSize = 15.sp, color = DiLinkColors.TextSecondary)
            Text(
                powerKw?.let { (if (it < 0) "⚡ " else "") + "%.0f kW".format(it) } ?: "— kW",
                style = TabularDigits, fontSize = 17.sp,
                color = when {
                    powerKw == null -> DiLinkColors.TextSecondary
                    powerKw < 0f -> Regen
                    else -> Color(0xFFBF5AF2)
                },
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

private fun DrawScope.arcRect(d: Float, inset: Float): Pair<Offset, Size> {
    val topLeft = Offset((size.width - d) / 2f + inset, (size.height - d) / 2f + inset)
    return topLeft to Size(d - inset * 2, d - inset * 2)
}

private fun DrawScope.arc(d: Float, inset: Float, stroke: Float, color: Color, start: Float, sweep: Float) {
    val (tl, s) = arcRect(d, inset)
    drawArc(color, start, sweep, false, tl, s, style = Stroke(stroke, cap = StrokeCap.Round))
}

/** Dış parlama (geniş, saydam) + gövde + parlak çekirdek: neon-cam görünümü. */
private fun DrawScope.neonArc(d: Float, inset: Float, stroke: Float, from: Color, to: Color, start: Float, sweep: Float) {
    if (sweep <= 0.2f) return
    val (tl, s) = arcRect(d, inset)
    drawArc(from.copy(alpha = 0.12f), start, sweep, false, tl, s, style = Stroke(stroke * 2.6f, cap = StrokeCap.Round))
    drawArc(from.copy(alpha = 0.28f), start, sweep, false, tl, s, style = Stroke(stroke * 1.6f, cap = StrokeCap.Round))
    drawArc(
        Brush.linearGradient(listOf(from, to), start = tl, end = Offset(tl.x + s.width, tl.y)),
        start, sweep, false, tl, s, style = Stroke(stroke, cap = StrokeCap.Round),
    )
    drawArc(Color.White.copy(alpha = 0.55f), start, sweep, false, tl, s, style = Stroke(stroke * 0.22f, cap = StrokeCap.Round))
    // uç parlaması
    val rad = Math.toRadians((start + sweep).toDouble())
    val r = s.width / 2f
    val tip = Offset(center.x + (cos(rad) * r).toFloat(), center.y + (sin(rad) * r).toFloat())
    drawCircle(Brush.radialGradient(listOf(Color.White, to.copy(alpha = 0f)), tip, stroke * 1.4f), stroke * 1.4f, tip)
}

private fun DrawScope.tick(d: Float, inset: Float, deg: Float, len: Float, color: Color, width: Float) {
    val rad = Math.toRadians(deg.toDouble())
    val r = d / 2f - inset
    val c = cos(rad).toFloat()
    val sn = sin(rad).toFloat()
    drawLine(color, Offset(center.x + c * r, center.y + sn * r), Offset(center.x + c * (r - len), center.y + sn * (r - len)), width, StrokeCap.Round)
}

/** SoC/SOH/menzil halkası. Şarj olurken halka "nefes alır". */
@Composable
fun BatteryRing(state: VehicleState, modifier: Modifier = Modifier) {
    val soc = state.snapshot.socPercent
    val charging = state.isCharging()
    val animSoc by animateFloatAsState((soc ?: 0f).coerceIn(0f, 100f), tween(900, easing = FastOutSlowInEasing), label = "soc")
    val pulse = rememberInfiniteTransition(label = "breath")
    val breath by pulse.animateFloat(0.35f, 1f, infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "b")
    val color = when {
        soc == null -> DiLinkColors.TextSecondary
        soc <= 15f -> DiLinkColors.Red
        soc <= 30f -> DiLinkColors.Orange
        else -> Regen
    }
    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val d = size.minDimension
            val stroke = d * 0.075f
            val inset = d * 0.12f
            val glow = if (charging) breath else 0.55f
            if (charging) drawCircle(
                Brush.radialGradient(listOf(color.copy(alpha = 0.22f * breath), Color.Transparent), center, d / 2f), d / 2f,
            )
            arc(d, inset, stroke, Color.White.copy(alpha = 0.06f), -90f, 360f)
            if (soc != null) {
                val (tl, s) = arcRect(d, inset)
                drawArc(color.copy(alpha = 0.18f * glow), -90f, 360f * animSoc / 100f, false, tl, s, style = Stroke(stroke * 2.4f, cap = StrokeCap.Round))
                drawArc(color, -90f, 360f * animSoc / 100f, false, tl, s, style = Stroke(stroke, cap = StrokeCap.Round))
                drawArc(Color.White.copy(alpha = 0.5f), -90f, 360f * animSoc / 100f, false, tl, s, style = Stroke(stroke * 0.2f, cap = StrokeCap.Round))
            }
            // SOH: ince iç halka
            state.snapshot.sohPercent?.let { soh ->
                val (tl, s) = arcRect(d, inset + stroke * 1.5f)
                drawArc(Cyan.copy(alpha = 0.55f), -90f, 360f * soh.coerceIn(0f, 100f) / 100f, false, tl, s, style = Stroke(stroke * 0.18f, cap = StrokeCap.Round))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(soc?.let { "${it.toInt()}" } ?: "—", style = TabularDigits, fontSize = 44.sp, color = DiLinkColors.TextPrimary)
            Text(if (charging) "% · şarj oluyor" else "% batarya", fontSize = 12.sp, color = DiLinkColors.TextSecondary)
            Text(
                state.snapshot.rangeKm?.let { "${it.toInt()} km" } ?: "— km",
                style = TabularDigits, fontSize = 16.sp, color = DiLinkColors.TextPrimary, modifier = Modifier.padding(top = 4.dp),
            )
            state.snapshot.sohPercent?.let { Text("SOH %${it.toInt()}", fontSize = 11.sp, color = Cyan) }
        }
    }
}

/**
 * Vektörel BYD Seal EV (arka-üst 3/4 görünüm): kayan şerit çizgileri hızla akar, tam genişlik
 * stop lambası, sinyal yanıp söner, vites/hız durumuna göre far ve fren ışığı değişir.
 */
@Composable
fun SealCarIllustration(state: VehicleState, modifier: Modifier = Modifier) {
    val speed = state.displaySpeedKmh
    val inf = rememberInfiniteTransition(label = "road")
    val roadPhase by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "rp")
    val blink by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(700, easing = LinearEasing)), label = "blink")
    val sig = state.snapshot.turnSignal
    val signalOn = sig != TurnSignal.NONE && blink < 0.5f
    val moving = speed > 1f
    val reversing = state.snapshot.gear == Gear.R

    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val vp = Offset(w / 2f, h * 0.08f)            // kaçış noktası
        val roadBottomHalf = w * 0.62f

        // yol yüzeyi
        val road = Path().apply {
            moveTo(vp.x - w * 0.02f, vp.y); lineTo(vp.x + w * 0.02f, vp.y)
            lineTo(w / 2f + roadBottomHalf, h); lineTo(w / 2f - roadBottomHalf, h); close()
        }
        drawPath(road, Brush.verticalGradient(listOf(Color(0x000F1624), Color(0xAA0F1624)), startY = vp.y, endY = h))

        // şerit kenarları
        for (side in listOf(-1f, 1f)) {
            val x0 = w / 2f + side * roadBottomHalf * 0.78f
            drawLine(
                Brush.verticalGradient(listOf(Color.Transparent, Cyan.copy(alpha = 0.55f)), startY = vp.y, endY = h),
                Offset(vp.x + side * w * 0.015f, vp.y), Offset(x0, h), 2.5.dp.toPx(), StrokeCap.Round,
            )
        }
        // akan kesik orta çizgiler (perspektif: t² ile uzaklaşır)
        val phase = if (moving) roadPhase else 0f
        for (k in 0 until 7) {
            val t0 = ((k + phase) / 7f)
            val t1 = t0 + 0.06f
            if (t1 > 1f) continue
            fun at(t: Float) = Offset(vp.x, vp.y + (h - vp.y) * t * t)
            for (side in listOf(-1f, 1f)) {
                val a = at(t0); val b = at(t1)
                val off0 = side * roadBottomHalf * 0.30f * t0 * t0
                val off1 = side * roadBottomHalf * 0.30f * t1 * t1
                drawLine(Color.White.copy(alpha = 0.18f + 0.5f * t0), Offset(a.x + off0, a.y), Offset(b.x + off1, b.y), (1f + 4f * t0).dp.toPx(), StrokeCap.Round)
            }
        }

        // ---- araç ----
        val cw = w * 0.46f                      // gövde genişliği
        val cx = w / 2f
        val base = h * 0.84f
        val bodyH = cw * 0.30f
        // gölge
        drawOval(Color.Black.copy(alpha = 0.55f), Offset(cx - cw * 0.62f, base - cw * 0.04f), Size(cw * 1.24f, cw * 0.16f))
        // tekerlekler
        val wheelW = cw * 0.15f
        for (side in listOf(-1f, 1f)) {
            drawRoundRect(
                Color(0xFF07090D), Offset(cx + side * cw * 0.40f - wheelW / 2f, base - bodyH * 0.42f),
                Size(wheelW, bodyH * 0.56f), CornerRadius(wheelW * 0.3f),
            )
        }
        // alt gövde (Seal'in alçak, geniş arka hattı)
        val body = Path().apply {
            moveTo(cx - cw * 0.50f, base - bodyH * 0.25f)
            cubicTo(cx - cw * 0.52f, base - bodyH * 0.9f, cx - cw * 0.46f, base - bodyH * 1.05f, cx - cw * 0.36f, base - bodyH * 1.12f)
            lineTo(cx + cw * 0.36f, base - bodyH * 1.12f)
            cubicTo(cx + cw * 0.46f, base - bodyH * 1.05f, cx + cw * 0.52f, base - bodyH * 0.9f, cx + cw * 0.50f, base - bodyH * 0.25f)
            quadraticBezierTo(cx, base - bodyH * 0.05f, cx - cw * 0.50f, base - bodyH * 0.25f)
            close()
        }
        drawPath(
            body,
            Brush.verticalGradient(
                listOf(Color(0xFF3A4658), Color(0xFF1A2230), Color(0xFF0C1018)),
                startY = base - bodyH * 1.12f, endY = base,
            ),
        )
        drawPath(body, Color.White.copy(alpha = 0.14f), style = Stroke(1.dp.toPx()))
        // kabin / tavan (fastback)
        val roofTop = base - bodyH * 1.95f
        val cabin = Path().apply {
            moveTo(cx - cw * 0.36f, base - bodyH * 1.10f)
            cubicTo(cx - cw * 0.33f, base - bodyH * 1.55f, cx - cw * 0.24f, roofTop, cx - cw * 0.14f, roofTop)
            lineTo(cx + cw * 0.14f, roofTop)
            cubicTo(cx + cw * 0.24f, roofTop, cx + cw * 0.33f, base - bodyH * 1.55f, cx + cw * 0.36f, base - bodyH * 1.10f)
            close()
        }
        drawPath(cabin, Brush.verticalGradient(listOf(Color(0xFF2A3446), Color(0xFF131A26)), startY = roofTop, endY = base - bodyH))
        // arka cam
        val glass = Path().apply {
            moveTo(cx - cw * 0.29f, base - bodyH * 1.18f)
            cubicTo(cx - cw * 0.26f, base - bodyH * 1.5f, cx - cw * 0.19f, roofTop + bodyH * 0.12f, cx - cw * 0.11f, roofTop + bodyH * 0.12f)
            lineTo(cx + cw * 0.11f, roofTop + bodyH * 0.12f)
            cubicTo(cx + cw * 0.19f, roofTop + bodyH * 0.12f, cx + cw * 0.26f, base - bodyH * 1.5f, cx + cw * 0.29f, base - bodyH * 1.18f)
            close()
        }
        drawPath(glass, Brush.linearGradient(listOf(Color(0xFF5A7192).copy(alpha = 0.85f), Color(0xFF0B1220)), start = Offset(cx - cw * 0.3f, roofTop), end = Offset(cx + cw * 0.2f, base - bodyH)))
        drawPath(glass, Color.White.copy(alpha = 0.10f), style = Stroke(1.dp.toPx()))

        // tam genişlik stop lambası (Seal imzası)
        val lightY = base - bodyH * 0.92f
        val braking = !moving && state.snapshot.gear != Gear.P
        val tailAlpha = if (braking || reversing) 1f else 0.7f
        drawLine(Color(0xFFFF2D3A).copy(alpha = 0.25f * tailAlpha), Offset(cx - cw * 0.44f, lightY), Offset(cx + cw * 0.44f, lightY), bodyH * 0.22f, StrokeCap.Round)
        drawLine(Color(0xFFFF453A).copy(alpha = tailAlpha), Offset(cx - cw * 0.44f, lightY), Offset(cx + cw * 0.44f, lightY), bodyH * 0.07f, StrokeCap.Round)
        if (reversing) {
            for (side in listOf(-1f, 1f)) drawCircle(Color.White, bodyH * 0.06f, Offset(cx + side * cw * 0.2f, base - bodyH * 0.55f))
        }
        // sinyaller
        if (signalOn) {
            val side = if (sig == TurnSignal.LEFT) -1f else 1f
            val p = Offset(cx + side * cw * 0.42f, lightY)
            drawCircle(Brush.radialGradient(listOf(DiLinkColors.Orange, Color.Transparent), p, bodyH * 0.5f), bodyH * 0.5f, p)
            drawCircle(DiLinkColors.Orange, bodyH * 0.08f, p)
        }
        // tavan parlaması
        drawLine(Color.White.copy(alpha = 0.22f), Offset(cx - cw * 0.12f, roofTop + 1.dp.toPx()), Offset(cx + cw * 0.12f, roofTop + 1.dp.toPx()), 1.5.dp.toPx(), StrokeCap.Round)
    }
}

/** Dynamic Island benzeri kapsül: navigasyon varsa canlı dönüş, yoksa saat + vites. */
@Composable
fun DynamicIslandCapsule(state: VehicleState, instruction: HudInstruction?, modifier: Modifier = Modifier) {
    val clock = rememberClockText()
    Row(
        modifier
            .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
            .clip(RoundedCornerShape(50))
            .background(Color.Black)
            .liquidGlass(50.dp, Color.Black, 0.92f)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (instruction != null) {
            TurnArrowMini(instruction.maneuver, Modifier.size(30.dp))
            Text(
                if (instruction.distanceMeters >= 1000) "%.1f km".format(instruction.distanceMeters / 1000f)
                else "${(instruction.distanceMeters + 5) / 10 * 10} m",
                style = TabularDigits, fontSize = 20.sp, color = DiLinkColors.TextPrimary,
            )
            Text(instruction.street.ifBlank { "—" }, fontSize = 15.sp, color = DiLinkColors.TextSecondary, maxLines = 1)
        } else {
            Text(clock, style = TabularDigits, fontSize = 18.sp, color = DiLinkColors.TextPrimary)
            val gear = state.snapshot.gear
            Text(
                if (gear == Gear.UNKNOWN || state.isDemo) "—" else gear.name,
                fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Cyan,
            )
        }
    }
}

@Composable
private fun TurnArrowMini(m: Maneuver, modifier: Modifier) {
    Canvas(modifier) {
        val deg = when (m) {
            Maneuver.LEFT -> -90f; Maneuver.RIGHT -> 90f
            Maneuver.SLIGHT_LEFT -> -45f; Maneuver.SLIGHT_RIGHT -> 45f
            Maneuver.SHARP_LEFT -> -135f; Maneuver.SHARP_RIGHT -> 135f
            Maneuver.UTURN -> 180f; Maneuver.ROUNDABOUT -> 90f
            else -> 0f
        }
        val sw = size.minDimension * 0.14f
        rotate(deg) {
            val p = Path().apply {
                moveTo(center.x, size.height * 0.92f); lineTo(center.x, size.height * 0.22f)
            }
            drawPath(p, Cyan, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            val head = Path().apply {
                moveTo(center.x, size.height * 0.04f)
                lineTo(center.x + sw * 1.8f, size.height * 0.36f)
                lineTo(center.x - sw * 1.8f, size.height * 0.36f)
                close()
            }
            drawPath(head, Cyan)
        }
    }
}

/** Multimedya ekranındaki CarPlay Ultra tarzı kadran sayfası. */
@Composable
fun ClusterDialScreen(
    state: VehicleState,
    onMirrorToCluster: () -> Unit,
    modifier: Modifier = Modifier,
    instruction: HudInstruction? = null,
) {
    BoxWithConstraints(modifier) {
        val wide = maxWidth > maxHeight
        if (wide) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.fillMaxWidth()) {
                    DynamicIslandCapsule(state, instruction, Modifier.align(Alignment.Center))
                    if (state.isDemo) DemoBadge(Modifier.align(Alignment.CenterEnd))
                }
                Row(
                    Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DualNeonGauge(state.displaySpeedKmh, state.trustedPowerKw(), Modifier.weight(1f).fillMaxHeight())
                    Box(Modifier.weight(1.15f).fillMaxHeight().liquidGlass()) {
                        SealCarIllustration(state, Modifier.fillMaxSize().padding(8.dp))
                        PrndSelector(
                            state.snapshot.gear, trusted = !state.isDemo,
                            modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp),
                        )
                    }
                    Column(Modifier.weight(0.85f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        BatteryRing(state, Modifier.weight(1f).align(Alignment.CenterHorizontally))
                        Column(Modifier.fillMaxWidth().liquidGlass().padding(14.dp)) { TpmsStrip(state.snapshot.tires) }
                    }
                }
                MirrorButton(onMirrorToCluster, Modifier.align(Alignment.CenterHorizontally))
            }
        } else {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                DynamicIslandCapsule(state, instruction)
                if (state.isDemo) DemoBadge()
                DualNeonGauge(state.displaySpeedKmh, state.trustedPowerKw(), Modifier.fillMaxWidth(0.88f))
                Box(Modifier.fillMaxWidth().aspectRatio(1.6f).liquidGlass()) {
                    SealCarIllustration(state, Modifier.fillMaxSize().padding(8.dp))
                }
                PrndSelector(state.snapshot.gear, trusted = !state.isDemo)
                BatteryRing(state, Modifier.fillMaxWidth(0.6f))
                Column(Modifier.fillMaxWidth().liquidGlass().padding(14.dp)) { TpmsStrip(state.snapshot.tires) }
                MirrorButton(onMirrorToCluster)
            }
        }
    }
}

@Composable
private fun MirrorButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Text(
        "Göstergeye Yansıt",
        color = DiLinkColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
        modifier = modifier
            .liquidGlass(22.dp, NeonBlue, 0.85f)
            .clickable(onClick = onClick)
            .padding(horizontal = 26.dp, vertical = 12.dp),
    )
}

/** Gösterge paneline (1920×720 `Presentation`) yansıtılan içerik: kadran | Seal | batarya. */
@Composable
fun ClusterProjectionContent(state: VehicleState, instruction: HudInstruction? = null) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        if (maxWidth > maxHeight * 1.4f) {
            Row(Modifier.fillMaxSize().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                DualNeonGauge(state.displaySpeedKmh, state.trustedPowerKw(), Modifier.weight(1f).fillMaxHeight())
                Box(Modifier.weight(1.4f).fillMaxHeight()) {
                    SealCarIllustration(state, Modifier.fillMaxSize())
                    DynamicIslandCapsule(state, instruction, Modifier.align(Alignment.TopCenter))
                    if (state.isDemo) Text("DEMO", color = DiLinkColors.Orange, fontSize = 12.sp, modifier = Modifier.align(Alignment.BottomCenter))
                }
                BatteryRing(state, Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            DualNeonGauge(state.displaySpeedKmh, state.trustedPowerKw(), Modifier.padding(8.dp))
        }
    }
}
