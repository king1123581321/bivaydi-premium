package com.bivaydi.premium.feature.telemetry

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.TrendingDown
import androidx.compose.material.icons.rounded.TrendingFlat
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.CupertinoTextField
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.MinLabelSize
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.displayNumber
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.core.vehicle.tripcomputer.GradeTrend
import com.bivaydi.premium.core.vehicle.tripcomputer.LaunchMeter
import com.bivaydi.premium.core.vehicle.tripcomputer.MobileDataQuota
import com.bivaydi.premium.core.vehicle.tripcomputer.MobileDataState
import com.bivaydi.premium.core.vehicle.tripcomputer.TripComputer
import com.bivaydi.premium.core.vehicle.tripcomputer.TripFormat
import com.bivaydi.premium.core.vehicle.tripcomputer.TripRecord
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val dateFmt = SimpleDateFormat("d MMM HH:mm", Locale("tr", "TR"))
private fun date(ms: Long) = dateFmt.format(Date(ms))

/**
 * Yol bilgisayarı bölümü. Sürüşte ([driving]) yalnız bir bakışta okunan değerler kalır (0–100 / puan / eğim);
 * düğmeler, listeler ve giriş alanları yalnız dururken görünür.
 */
@Composable
fun TripComputerSection(
    computer: TripComputer,
    state: VehicleState,
    personalRangeKm: Double?,
    avgKwhPerKm: Double?,
    modifier: Modifier = Modifier,
) {
    val driving = state.displaySpeedKmh > 5f
    Column(modifier, verticalArrangement = Arrangement.spacedBy(24.dp)) {
        LaunchSection(computer, driving)
        GForceSection(computer, driving)
        ScoreSection(computer)
        GradeSection(computer)
        if (!driving) {
            EnergySection(computer, state, personalRangeKm, avgKwhPerKm)
            TripsSection(computer)
            DataSection(computer)
        }
    }
}

@Composable
private fun BigValue(eyebrowText: String, value: String, note: String?, valueColor: androidx.compose.ui.graphics.Color? = null) {
    val p = LocalApplePalette.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp)) {
        Text(eyebrowText.uppercase(), style = eyebrow(MinLabelSize, p.secondaryLabel))
        Text(value, style = displayNumber(56.sp, color = valueColor ?: p.label), maxLines = 1)
        if (note != null) Text(note, style = textStyle(MinLabelSize, FontWeight.Normal, p.secondaryLabel), maxLines = 3)
    }
}

@Composable
private fun LaunchSection(c: TripComputer, driving: Boolean) {
    val ui by c.launch.collectAsState()
    val history by c.launchHistory.collectAsState()
    var now by remember { mutableLongStateOf(0L) }
    LaunchedEffect(ui.phase) {
        while (ui.phase == LaunchMeter.Phase.RUNNING) { now = c.launchElapsedMs(); delay(100) }
    }
    val p = LocalApplePalette.current
    val (value, note) = when (ui.phase) {
        LaunchMeter.Phase.ARMED -> "Hazır" to (if (ui.autoArmed) "P→D algılandı · kalkışta başlar" else "Kalkışta başlar")
        LaunchMeter.Phase.RUNNING -> TripFormat.seconds(now) to null
        LaunchMeter.Phase.DONE, LaunchMeter.Phase.OFF -> (ui.lastRun?.let { TripFormat.seconds(it.durationMs) } ?: "—") to
            (ui.lastRun?.accuracyNote ?: "Vites P'den D'ye alınınca kendiliğinden hazırlanır.")
    }
    GroupedSection(
        header = "0–100 km/s",
        footer = if (driving) null else "Yalnız kapalı ve güvenli alanda deneyin. Süre, hız örnekleri arasında enterpolasyonla bulunur.",
    ) {
        BigValue("Süre", value, note, if (ui.phase == LaunchMeter.Phase.ARMED) p.green else null)
        if (!driving) {
            Row(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (ui.phase == LaunchMeter.Phase.ARMED) PillButton("Kapat", onClick = c::disarmLaunch)
                else PillButton("Elle hazırla", onClick = c::armLaunch, primary = true)
                if (history.isNotEmpty()) PillButton("Geçmişi sil", onClick = c::clearLaunchHistory, tint = p.red)
            }
            history.take(5).forEachIndexed { i, r ->
                GroupedRow(TripFormat.seconds(r.durationMs), subtitle = date(r.atMs) + " · " + r.accuracyNote, divider = i < minOf(4, history.size - 1))
            }
        }
    }
}

@Composable
private fun ScoreSection(c: TripComputer) {
    val d by c.drive.collectAsState()
    val p = LocalApplePalette.current
    val score = d.score
    val color = when { score == null -> p.secondaryLabel; score >= 80 -> p.green; score >= 60 -> p.orange; else -> p.red }
    GroupedSection(header = "Sürüş puanı") {
        BigValue(
            if (d.active) "Bu yolculuk · ${TripFormat.km(d.distanceKm)}" else "Yolculuk yok",
            score?.toString() ?: "—",
            d.tip,
            color,
        )
        GroupedRow("Sert fren", value = d.hardBrakes.toString())
        GroupedRow("Sert hızlanma", value = d.hardAccels.toString())
        GroupedRow("Sert viraj", value = d.hardCorners.toString(), divider = false)
    }
}

@Composable
private fun GradeSection(c: TripComputer) {
    val g by c.grade.collectAsState()
    val baro by c.hasBarometer.collectAsState()
    val p = LocalApplePalette.current
    GroupedSection(header = "Eğim") {
        val r = g
        if (r == null) {
            BigValue("Ölçülemiyor", "—",
                if (baro) "Basınç sensörü var; en az 80 m hareket gerekir."
                else "Basınç sensörü yok; GPS rakımı şu an güvenilir değil, gösterilmiyor.")
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    BigValue(
                        when (r.trend) { GradeTrend.UPHILL -> "Yokuş"; GradeTrend.DOWNHILL -> "İniş"; GradeTrend.FLAT -> "Düz" },
                        TripFormat.grade(r.percent),
                        r.source.label + " · ±" + TripFormat.grade(r.stdErrPercent).removePrefix("+"),
                    )
                }
                Icon(
                    when (r.trend) {
                        GradeTrend.UPHILL -> Icons.Rounded.TrendingUp
                        GradeTrend.DOWNHILL -> Icons.Rounded.TrendingDown
                        GradeTrend.FLAT -> Icons.Rounded.TrendingFlat
                    },
                    contentDescription = null, tint = if (r.trend == GradeTrend.FLAT) p.secondaryLabel else p.orange,
                    modifier = Modifier.padding(end = 24.dp).width(56.dp).height(56.dp),
                )
            }
        }
    }
}

@Composable
private fun EnergySection(c: TripComputer, state: VehicleState, personalRangeKm: Double?, avgKwhPerKm: Double?) {
    val now by c.chargeNow.collectAsState()
    val charges by c.charges.collectAsState()
    val p = LocalApplePalette.current
    GroupedSection(
        header = "Şarj ve tüketim",
        footer = if (state.isDemo) "Araç verisi doğrulanmadı (demo). Menzil, tüketim ve şarj yalnız gerçek kaynaktan (OverDrive) hesaplanır."
        else "Kişisel menzil = kalan enerji / son ~300 km ortalama tüketim.",
    ) {
        GroupedRow("Kişisel menzil", icon = Icons.Rounded.Route, iconTint = p.green,
            value = personalRangeKm?.takeIf { !state.isDemo }?.let { "≈ ${it.roundToInt()} km" } ?: "—")
        GroupedRow("Ortalama tüketim", subtitle = "Son ~300 km gerçek sürüş",
            value = (if (state.isDemo) null else TripFormat.consumption(avgKwhPerKm?.times(100))) ?: "—")
        if (now.charging) {
            GroupedRow("Şarj oluyor", icon = Icons.Rounded.Bolt, iconTint = p.green,
                value = "%.1f kW · %s".format(Locale.US, now.kw, TripFormat.kwh(now.addedKwh)).replace('.', ','))
        }
        charges.take(5).forEachIndexed { i, s ->
            val soc = if (s.startSoc != null && s.endSoc != null) " · %${s.startSoc!!.roundToInt()} → %${s.endSoc!!.roundToInt()}" else ""
            GroupedRow(
                "Şarj · " + TripFormat.kwh(s.addedKwh),
                subtitle = date(s.startMs) + " · " + TripFormat.duration(s.durationMs) + soc,
                divider = i < minOf(4, charges.size - 1),
            )
        }
    }
}

@Composable
private fun TripsSection(c: TripComputer) {
    val trips by c.trips.collectAsState()
    var open by remember { mutableStateOf<TripRecord?>(null) }
    val p = LocalApplePalette.current
    val sel = open
    if (sel != null) {
        GroupedSection(header = "Yolculuk · " + date(sel.startMs), footer = sel.tip) {
            GroupedRow("Başlangıç", value = date(sel.startMs))
            GroupedRow("Bitiş", value = date(sel.endMs))
            GroupedRow("Mesafe", value = TripFormat.km(sel.distanceKm))
            GroupedRow("Süre", subtitle = "Hareket: " + TripFormat.duration(sel.movingMs), value = TripFormat.duration(sel.durationMs))
            GroupedRow("Ortalama hız", value = sel.avgSpeedKmh?.let { "${it.roundToInt()} km/s" } ?: "—")
            GroupedRow("En yüksek hız", value = "${sel.maxSpeedKmh.roundToInt()} km/s")
            GroupedRow("Tüketim", subtitle = if (sel.energyKwh == null) "Doğrulanmış araç verisi yoktu" else null,
                value = TripFormat.consumption(sel.consumptionKwhPer100) ?: "—")
            if (sel.peakBrakeG != null) {
                GroupedRow("Tepe g", subtitle = "Fren · hızlanma · viraj",
                    value = listOf(sel.peakBrakeG, sel.peakAccelG, sel.peakLateralG).joinToString(" · ") { TripFormat.g(it ?: 0.0) })
            }
            GroupedRow("Puan", subtitle = "Fren ${sel.hardBrakes} · Hızlanma ${sel.hardAccels} · Viraj ${sel.hardCorners}",
                value = sel.score?.toString() ?: "—", divider = false)
            Row(Modifier.padding(18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton("Listeye dön", onClick = { open = null }, primary = true)
                PillButton("Sil", onClick = { c.deleteTrip(sel.startMs); open = null }, tint = p.red)
            }
        }
        return
    }
    GroupedSection(header = "Yolculuklar", footer = if (trips.isEmpty()) "Araç 5 km/s'i geçince yolculuk başlar, P'ye alınca ya da 5 dk durunca kaydedilir." else null) {
        if (trips.isEmpty()) GroupedRow("Henüz kayıt yok", divider = false)
        trips.take(20).forEachIndexed { i, t ->
            GroupedRow(
                date(t.startMs) + " · " + TripFormat.km(t.distanceKm),
                subtitle = TripFormat.duration(t.durationMs) + (TripFormat.consumption(t.consumptionKwhPer100)?.let { " · $it" } ?: ""),
                value = t.score?.toString(),
                divider = i < minOf(19, trips.size - 1),
                onClick = { open = t },
            )
        }
    }
}

@Composable
private fun DataSection(c: TripComputer) {
    val st by c.dataUsage.collectAsState()
    val ctx = LocalContext.current
    val p = LocalApplePalette.current
    var quotaText by remember { mutableStateOf(c.dataReader.quotaBytes?.let { (it.toDouble() / MobileDataQuota.GB).toString().replace('.', ',') } ?: "") }
    var dayText by remember { mutableStateOf(c.dataReader.resetDay.toString()) }
    GroupedSection(header = "Araç SIM'i · mobil veri", footer = "Yalnız bu cihazın mobil veri sayacı okunur; operatörün sayacından biraz farklı olabilir.") {
        when (val s = st) {
            MobileDataState.Unknown -> GroupedRow("Okunuyor…", divider = false)
            MobileDataState.NoSim -> GroupedRow("SIM yok", subtitle = "Araçta takılı ya da etkin SIM bulunamadı.", divider = false)
            is MobileDataState.Unavailable -> GroupedRow("Okunamadı", subtitle = "Sistem veri istatistiği vermedi (${s.reason}).", divider = false)
            MobileDataState.NoPermission -> {
                GroupedRow("İzin yok", subtitle = "Kullanılan veriyi görmek için \"Kullanım erişimi\" iznini verin.", divider = false)
                Row(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PillButton("İzni aç", primary = true, onClick = { runCatching { ctx.startActivity(c.dataReader.usageAccessIntent()) } })
                    PillButton("Yeniden dene", onClick = c::refreshDataUsage)
                }
            }
            is MobileDataState.Ok -> {
                BigValue(
                    if (s.remainingBytes != null) "Kalan" else "Bu dönem kullanılan",
                    MobileDataQuota.format(s.remainingBytes ?: s.usedBytes),
                    "Kullanılan " + MobileDataQuota.format(s.usedBytes) + " · " + date(s.periodStartMs) + "'den beri" +
                        (s.operatorName?.let { " · $it" } ?: ""),
                    s.usedFraction?.let { if (it >= 0.9) p.red else if (it >= 0.75) p.orange else null },
                )
                s.usedFraction?.let { f ->
                    Box(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 16.dp).fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(p.fill)) {
                        Box(Modifier.fillMaxWidth(f.toFloat()).height(8.dp).background(if (f >= 0.9) p.red else if (f >= 0.75) p.orange else p.green))
                    }
                }
            }
        }
        Row(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CupertinoTextField(quotaText, { quotaText = it }, placeholder = "Kota (GB)", modifier = Modifier.weight(1f), maxLines = 1)
            CupertinoTextField(dayText, { dayText = it.filter(Char::isDigit).take(2) }, placeholder = "Yenilenme günü", modifier = Modifier.weight(1f), maxLines = 1)
            PillButton("Kaydet", onClick = {
                val q = MobileDataQuota.parseGb(quotaText)
                c.setDataQuota(q?.takeIf { it > 0 }, dayText.toIntOrNull() ?: 1)
            })
        }
    }
}
