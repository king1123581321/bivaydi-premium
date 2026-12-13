package com.bivaydi.premium.feature.telemetry

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.Caption
import com.bivaydi.premium.core.ui.DemoBadge
import com.bivaydi.premium.core.ui.DiLinkColors
import com.bivaydi.premium.core.ui.GlassCard
import com.bivaydi.premium.core.ui.LocalDiLinkTokens
import com.bivaydi.premium.core.ui.SectionTitle
import com.bivaydi.premium.core.vehicle.AccelerationTimer
import com.bivaydi.premium.core.vehicle.TelemetryCalculator
import com.bivaydi.premium.core.vehicle.model.GpsSample
import com.bivaydi.premium.core.vehicle.model.TelemetryPoint
import com.bivaydi.premium.core.vehicle.model.TireSet
import com.bivaydi.premium.core.vehicle.model.TripStats
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.core.vehicle.settings.AppSettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TelemetryScreen(
    state: VehicleState,
    history: List<TelemetryPoint>,
    trip: TripStats,
    gpsSamples: StateFlow<GpsSample?>,
    settings: AppSettings,
    onResetTrip: () -> Unit,
    modifier: Modifier = Modifier,
    /** Yol bilgisayarı (0–100, puan, eğim, yolculuklar, şarj, SIM verisi); null ise eski 0–100 kartı. */
    tripComputer: com.bivaydi.premium.core.vehicle.tripcomputer.TripComputer? = null,
    personalRangeKm: Double? = null,
    avgKwhPerKm: Double? = null,
) {
    val s = state.snapshot
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (state.isDemo) {
            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DemoBadge()
                    Caption(
                        "  OEM verisi (SoC, SOH, 12V, HV, TPMS, güç) şu an demo kaynaktan geliyor. " +
                            "Hız, mesafe ve 0–100 gerçek GPS ile ölçülür.",
                        Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassCard(Modifier.widthIn(min = 260.dp)) {
                SectionTitle("Batarya")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Ring(s.socPercent, Modifier.size(110.dp))
                    Column {
                        Metric("SoC", s.socPercent?.let { "%.1f %%".format(it) })
                        Metric("SOH", s.sohPercent?.let { "%.1f %%".format(it) })
                        Metric("Menzil", s.rangeKm?.let { "${it.roundToInt()} km" })
                    }
                }
            }
            GlassCard(Modifier.widthIn(min = 260.dp)) {
                SectionTitle("Elektrik")
                Metric("HV gerilim", s.hvVoltage?.let { "%.0f V".format(it) })
                Metric("12V akü", s.lv12Voltage?.let { "%.2f V".format(it) },
                    warn = s.lv12Voltage?.let { it < 12.2f } == true)
                Metric("Anlık güç", s.powerKw?.let { "%.1f kW".format(it) })
            }
            GlassCard(Modifier.widthIn(min = 300.dp)) {
                SectionTitle("Lastikler (TPMS)")
                TireGrid(s.tires)
            }
        }

        GlassCard(Modifier.fillMaxWidth()) {
            SectionTitle("Güç ve hız (son 10 dk)")
            LineChart(
                history,
                listOf(
                    { p: TelemetryPoint -> p.powerKw } to DiLinkColors.Orange,
                    { p: TelemetryPoint -> p.speedKmh } to LocalDiLinkTokens.current.accent,
                ),
                Modifier.fillMaxWidth().height(160.dp),
            )
            Caption("Turuncu: güç (kW) · Mavi: hız (km/s)")
        }

        TripCard(trip, settings, onResetTrip)
        if (tripComputer != null) {
            TripComputerSection(tripComputer, state, personalRangeKm, avgKwhPerKm, Modifier.fillMaxWidth())
        } else {
            AccelerationCard(gpsSamples)
        }
    }
}

@Composable
private fun Metric(label: String, value: String?, warn: Boolean = false) {
    Row(Modifier.padding(vertical = 2.dp)) {
        Text("$label  ", color = DiLinkColors.TextSecondary, fontSize = 14.sp)
        Text(value ?: "—", color = if (warn) DiLinkColors.Red else DiLinkColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun Ring(percent: Float?, modifier: Modifier) {
    val ok = LocalDiLinkTokens.current.success
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(110.dp)) {
            val st = size.minDimension * 0.1f
            val inset = st / 2
            val arc = Size(size.width - st, size.height - st)
            drawArc(DiLinkColors.Track, -90f, 360f, false, Offset(inset, inset), arc, style = Stroke(st))
            if (percent != null) {
                val color = if (percent < 20f) DiLinkColors.Red else ok
                drawArc(color, -90f, 3.6f * percent, false, Offset(inset, inset), arc, style = Stroke(st, cap = StrokeCap.Round))
            }
        }
        Text(percent?.let { "${it.roundToInt()}%" } ?: "—", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = DiLinkColors.TextPrimary)
    }
}

@Composable
private fun TireGrid(tires: TireSet?) {
    if (tires == null) { Caption("TPMS verisi yok"); return }
    val all = tires.all()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(all.subList(0, 2), all.subList(2, 4)).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (label, t) ->
                    val warn = t.isLow || t.isHigh
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                            .background(if (warn) DiLinkColors.Red.copy(alpha = .2f) else DiLinkColors.Track).padding(10.dp),
                    ) {
                        Caption(label)
                        Text("%.2f bar".format(t.pressureBar), fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                            color = if (warn) DiLinkColors.Red else DiLinkColors.TextPrimary)
                        Caption("${t.pressureKpa.roundToInt()} kPa" + (t.temperatureC?.let { " · %.0f°C".format(it) } ?: ""))
                    }
                }
            }
        }
    }
}

@Composable
private fun LineChart(
    points: List<TelemetryPoint>,
    series: List<Pair<(TelemetryPoint) -> Float?, Color>>,
    modifier: Modifier,
) {
    Canvas(modifier.clip(RoundedCornerShape(12.dp)).background(Color(0x22000000))) {
        if (points.size < 2) return@Canvas
        for (i in 1..3) {
            val y = size.height * i / 4
            drawLine(DiLinkColors.Track, Offset(0f, y), Offset(size.width, y), 1f)
        }
        val t0 = points.first().timeMs
        val span = (points.last().timeMs - t0).coerceAtLeast(1L).toFloat()
        series.forEach { (selector, color) ->
            val values = points.mapNotNull { p -> selector(p)?.let { p.timeMs to it } }
            if (values.size < 2) return@forEach
            val min = minOf(0f, values.minOf { it.second })
            val max = values.maxOf { it.second }.coerceAtLeast(min + 1f)
            val path = Path()
            values.forEachIndexed { i, (t, v) ->
                val x = (t - t0) / span * size.width
                val y = size.height - (v - min) / (max - min) * size.height
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color, style = Stroke(3f, cap = StrokeCap.Round))
        }
    }
}

@Composable
private fun TripCard(trip: TripStats, settings: AppSettings, onReset: () -> Unit) {
    val elec by settings.electricityPrice.collectAsState()
    val fuel by settings.fuelPrice.collectAsState()
    val ice by settings.iceConsumption.collectAsState()
    val cons = TelemetryCalculator.consumptionKwhPer100Km(trip.energyKwh, trip.distanceKm)
    val saving = TelemetryCalculator.savingsVsIce(trip.distanceKm, trip.energyKwh, elec.toDouble(), ice.toDouble(), fuel.toDouble())
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("Yolculuk · tüketim ve tasarruf", Modifier.weight(1f))
            OutlinedButton(onClick = onReset) { Text("Sıfırla") }
        }
        Metric("Mesafe (GPS)", "%.2f km".format(trip.distanceKm))
        Metric("Enerji", "%.2f kWh".format(trip.energyKwh))
        Metric("Rejen", "%.2f kWh".format(trip.regenKwh))
        Metric("Ortalama", cons?.let { "%.1f kWh/100 km".format(it) })
        Metric("Benzinli araca göre tasarruf", "%.2f ₺".format(saving))
        Caption("Fiyatlar örnek değerdir; kendi değerlerinizi girin.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField("₺/kWh", elec, settings::setElectricityPrice, Modifier.weight(1f))
            NumberField("₺/L yakıt", fuel, settings::setFuelPrice, Modifier.weight(1f))
            NumberField("L/100 km", ice, settings::setIceConsumption, Modifier.weight(1f))
        }
    }
}

@Composable
private fun NumberField(label: String, value: Float, onChange: (Float) -> Unit, modifier: Modifier) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { t -> text = t; t.replace(',', '.').toFloatOrNull()?.takeIf { it >= 0f }?.let(onChange) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier,
    )
}

@Composable
private fun AccelerationCard(gpsSamples: StateFlow<GpsSample?>) {
    val timer = remember { AccelerationTimer() }
    var phase by remember { mutableStateOf(timer.phase) }
    var now by remember { mutableLongStateOf(0L) }
    var armed by remember { mutableStateOf(false) }
    val results = remember { mutableStateListOf<Long>() }
    val sample by gpsSamples.collectAsState()

    LaunchedEffect(sample, armed) {
        val g = sample ?: return@LaunchedEffect
        if (!armed) return@LaunchedEffect
        timer.feed(g.timeMs, g.speedKmh)?.let { results.add(0, it) }
        phase = timer.phase
        now = g.timeMs
    }
    LaunchedEffect(phase) {
        while (phase == AccelerationTimer.Phase.RUNNING) { delay(100); now += 100 }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        SectionTitle("0–100 km/s kronometresi (GPS)")
        Caption("Yalnızca kapalı ve güvenli alanda kullanın. GPS örnekleme sıklığı (~1–2 Hz) nedeniyle ±0,3 sn hata olabilir.")
        val text = when (phase) {
            AccelerationTimer.Phase.IDLE -> if (armed) "Durun…" else "Hazır değil"
            AccelerationTimer.Phase.ARMED -> "Hazır — kalkışta başlar"
            AccelerationTimer.Phase.RUNNING -> "%.1f s".format(timer.elapsedMs(now) / 1000f)
            AccelerationTimer.Phase.FINISHED -> "%.2f s".format((timer.resultMs ?: 0) / 1000f)
        }
        Text(text, fontSize = 40.sp, fontWeight = FontWeight.SemiBold, color = DiLinkColors.TextPrimary)
        Caption(sample?.let { "GPS: %.1f km/s (%s)".format(it.speedKmh, if (it.speedFromDoppler) "Doppler" else "konumdan") } ?: "GPS yok")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { timer.reset(); armed = true; phase = timer.phase }) { Text(if (armed) "Yeniden kur" else "Kur") }
            OutlinedButton(onClick = { armed = false; timer.reset(); phase = timer.phase }) { Text("Kapat") }
        }
        if (results.isNotEmpty()) Caption("Son ölçümler: " + results.take(5).joinToString { "%.2f s".format(it / 1000f) })
    }
}
