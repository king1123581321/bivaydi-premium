package com.bivaydi.premium.feature.launcher

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.Caption
import com.bivaydi.premium.core.ui.DemoBadge
import com.bivaydi.premium.core.ui.DiLinkColors
import com.bivaydi.premium.core.ui.GlassCard
import com.bivaydi.premium.core.ui.LocalDiLinkTokens
import com.bivaydi.premium.core.ui.SectionTitle
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.TireSet
import com.bivaydi.premium.core.vehicle.model.VehicleState
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val START_ANGLE = 140f
private const val SWEEP_ANGLE = 260f
private const val MAX_POWER_KW = 160f

/** Apple tarzı kadran: 260° hız yayı, iç güç/rejen yayı, en içte batarya halkası. */
@Composable
fun ClusterDial(state: VehicleState, modifier: Modifier = Modifier, maxSpeed: Float = 240f) {
    val tokens = LocalDiLinkTokens.current
    val speed by animateFloatAsState(state.displaySpeedKmh.coerceIn(0f, maxSpeed), tween(350), label = "speed")
    val power by animateFloatAsState(state.snapshot.powerKw ?: 0f, tween(350), label = "power")
    val soc = state.snapshot.socPercent

    BoxWithConstraints(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        val base = maxWidth.value
        Canvas(Modifier.fillMaxSize()) {
            val d = size.minDimension
            val stroke = d * 0.055f
            ring(d, stroke / 2 + 4f, stroke, DiLinkColors.Track, START_ANGLE, SWEEP_ANGLE)
            ring(d, stroke / 2 + 4f, stroke, tokens.accent, START_ANGLE, SWEEP_ANGLE * (speed / maxSpeed))
            ticks(d, stroke, maxSpeed)

            // Güç: üstten saat yönünde tüketim (turuncu), ters yönde rejen (yeşil).
            val pInset = stroke * 2.6f
            val pStroke = stroke * 0.45f
            ring(d, pInset, pStroke, DiLinkColors.Track, 205f, 130f)
            val frac = (abs(power) / MAX_POWER_KW).coerceIn(0f, 1f) * 65f
            if (power >= 0f) ring(d, pInset, pStroke, DiLinkColors.Orange, 270f, frac)
            else ring(d, pInset, pStroke, tokens.success, 270f - frac, frac)

            // Batarya halkası
            val bInset = stroke * 3.6f
            val bStroke = stroke * 0.35f
            ring(d, bInset, bStroke, DiLinkColors.Track, -90f, 360f)
            if (soc != null) {
                val c = when {
                    soc < 15f -> DiLinkColors.Red
                    soc < 30f -> DiLinkColors.Orange
                    else -> tokens.success
                }
                ring(d, bInset, bStroke, c, -90f, 3.6f * soc)
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                speed.roundToInt().toString(),
                fontSize = (base * 0.2f).sp, fontWeight = FontWeight.SemiBold, color = DiLinkColors.TextPrimary,
            )
            Text("km/s", fontSize = (base * 0.045f).sp, color = DiLinkColors.TextSecondary)
            Text(
                soc?.let { "%${it.roundToInt()}" } ?: "SoC —",
                fontSize = (base * 0.05f).sp, color = DiLinkColors.TextPrimary,
            )
            state.snapshot.powerKw?.let {
                Text("%.0f kW".format(it), fontSize = (base * 0.04f).sp, color = DiLinkColors.TextSecondary)
            }
        }
    }
}

private fun DrawScope.ring(d: Float, inset: Float, stroke: Float, color: Color, start: Float, sweep: Float) {
    if (sweep <= 0f) return
    val arc = Size(d - 2 * inset, d - 2 * inset)
    val topLeft = Offset((size.width - arc.width) / 2, (size.height - arc.height) / 2)
    drawArc(color, start, sweep, false, topLeft, arc, style = Stroke(stroke, cap = StrokeCap.Round))
}

private fun DrawScope.ticks(d: Float, stroke: Float, maxSpeed: Float) {
    val c = Offset(size.width / 2, size.height / 2)
    val rOuter = d / 2 - stroke * 1.4f
    val steps = (maxSpeed / 20f).toInt()
    for (i in 0..steps) {
        val a = Math.toRadians((START_ANGLE + SWEEP_ANGLE * i / steps).toDouble())
        val major = i % 2 == 0
        val rInner = rOuter - stroke * (if (major) 0.55f else 0.3f)
        drawLine(
            color = if (major) DiLinkColors.TextSecondary else DiLinkColors.Track,
            start = Offset(c.x + rInner * cos(a).toFloat(), c.y + rInner * sin(a).toFloat()),
            end = Offset(c.x + rOuter * cos(a).toFloat(), c.y + rOuter * sin(a).toFloat()),
            strokeWidth = 3f,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
fun PrndSelector(gear: Gear, trusted: Boolean, modifier: Modifier = Modifier) {
    val tokens = LocalDiLinkTokens.current
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(Gear.P, Gear.R, Gear.N, Gear.D).forEach { g ->
                val active = g == gear
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))
                        .background(if (active) tokens.accent else DiLinkColors.Track),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(g.name, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                        color = if (active) Color.White else DiLinkColors.TextSecondary)
                }
            }
        }
        if (!trusted) Caption("Vites: demo/doğrulanmamış", Modifier.padding(top = 4.dp))
    }
}

@Composable
fun TpmsStrip(tires: TireSet?, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (tires == null) {
            Caption("TPMS verisi yok (OEM erişimi gerekli)")
            return@Row
        }
        tires.all().forEach { (label, t) ->
            val warn = t.isLow || t.isHigh
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                    .background(if (warn) DiLinkColors.Red.copy(alpha = 0.2f) else DiLinkColors.Track)
                    .padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(label, fontSize = 11.sp, color = DiLinkColors.TextSecondary, textAlign = TextAlign.Center)
                Text("%.1f bar".format(t.pressureBar), fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    color = if (warn) DiLinkColors.Red else DiLinkColors.TextPrimary)
                t.temperatureC?.let { Text("%.0f°C".format(it), fontSize = 11.sp, color = DiLinkColors.TextSecondary) }
            }
        }
    }
}

/** Kadran ekranı: yatayda kadran solda + bilgiler sağda, dikeyde alt alta. */
@Composable
fun ClusterDialScreen(state: VehicleState, onMirrorToCluster: () -> Unit, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        val wide = maxWidth > maxHeight
        val info: @Composable (Modifier) -> Unit = { m ->
            Column(m.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle("Sürüş", Modifier.weight(1f))
                        if (state.isDemo) DemoBadge()
                    }
                    PrndSelector(state.snapshot.gear, trusted = !state.isDemo, modifier = Modifier.fillMaxWidth())
                    Caption(
                        "Hız kaynağı: " + (state.gps?.let { "GPS (±%.0f m)".format(it.accuracyM) } ?: "GPS bekleniyor"),
                    )
                    state.snapshot.rangeKm?.let { Caption("Menzil ≈ %.0f km".format(it)) }
                }
                GlassCard(Modifier.fillMaxWidth()) {
                    SectionTitle("Lastikler")
                    TpmsStrip(state.snapshot.tires)
                }
                Button(onClick = onMirrorToCluster, modifier = Modifier.fillMaxWidth()) {
                    Text("Göstergeye Yansıt")
                }
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                ClusterDial(state, Modifier.weight(1.1f))
                info(Modifier.weight(1f))
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                ClusterDial(state, Modifier.fillMaxWidth(0.9f).align(Alignment.CenterHorizontally))
                info(Modifier.weight(1f))
            }
        }
    }
}

/** Gösterge paneline yansıtılan sade içerik. */
@Composable
fun ClusterProjectionContent(state: VehicleState) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        if (maxWidth > maxHeight * 1.4f) {
            Row(Modifier.fillMaxSize().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                ClusterDial(state, Modifier.weight(1f))
                Column(Modifier.weight(1.3f).padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrndSelector(state.snapshot.gear, trusted = !state.isDemo)
                    TpmsStrip(state.snapshot.tires)
                    if (state.isDemo) Text("DEMO", color = DiLinkColors.Orange, style = MaterialTheme.typography.labelMedium)
                }
            }
        } else {
            ClusterDial(state, Modifier.padding(8.dp))
        }
    }
}
