package com.bivaydi.premium.feature.telemetry

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.MinLabelSize
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.displayNumber
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.tripcomputer.GSample
import com.bivaydi.premium.core.vehicle.tripcomputer.GSource
import com.bivaydi.premium.core.vehicle.tripcomputer.TripComputer
import com.bivaydi.premium.core.vehicle.tripcomputer.TripFormat
import kotlin.math.roundToInt

/** Diyagramın dış halkası (g). */
private const val G_MAX = 1.0

/**
 * G kuvveti ölçer: G-G diyagramı (yanal yatay eksen, sağ = sağa viraj; boyuna dikey eksen, yukarı = hızlanma),
 * son ~3 sn iz, tepe değerler. Kalibrasyon yokken nokta çizilmez; yalnız toplam yatay g ve "kalibre ediliyor".
 * Sürüşte ([driving]) yalnız diyagram ve tek büyük değer; düğmeler ve tepe listesi gizli.
 */
@Composable
internal fun GForceSection(c: TripComputer, driving: Boolean) {
    val now by c.gNow.collectAsState()
    val trail by c.gTrail.collectAsState()
    val peaks by c.gPeaks.collectAsState()
    val calibrated by c.gCalibrated.collectAsState()
    val progress by c.gCalProgress.collectAsState()
    val p = LocalApplePalette.current
    val s = now
    val hasAxes = s?.longG != null && s.source != GSource.ACCELEROMETER_UNCALIBRATED

    GroupedSection(
        header = "G kuvveti",
        footer = if (driving) null else when {
            s == null -> "İvmeölçer ya da GPS verisi bekleniyor."
            s.source == GSource.GPS -> "İvmeölçer yok; boyuna g GPS hız türevinden, yanal g hız × yön değişiminden (yaklaşık)."
            !calibrated -> "Kalibre ediliyor (%${(progress * 100).roundToInt()}): düz yolda birkaç kez hızlanıp yavaşlayın. Cihazın araçtaki yönü otomatik bulunur."
            else -> "Cihazın yeri değişirse kalibrasyon kendiliğinden yenilenir."
        },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            GgDiagram(trail, s.takeIf { hasAxes }, Modifier.widthIn(max = 280.dp).weight(1f).aspectRatio(1f))
            Column(Modifier.weight(1f)) {
                Text((if (hasAxes || s == null) "Toplam" else "Kalibre ediliyor").uppercase(), style = eyebrow(MinLabelSize, p.secondaryLabel))
                Text(s?.let { TripFormat.g(it.totalG) } ?: "—", style = displayNumber(56.sp, color = p.label), maxLines = 1)
                if (hasAxes) {
                    val lg = s!!.longG!!
                    val la = s.latG ?: 0.0
                    Text(
                        (if (lg >= 0) "Hızlanma " else "Fren ") + TripFormat.g(kotlin.math.abs(lg)) + " · " +
                            (if (la >= 0) "Sağ " else "Sol ") + TripFormat.g(kotlin.math.abs(la)),
                        style = textStyle(MinLabelSize, FontWeight.Normal, p.secondaryLabel),
                    )
                }
                s?.let { Text(it.source.label, style = textStyle(MinLabelSize, FontWeight.Normal, p.tertiaryLabel)) }
            }
        }
        if (!driving) {
            GroupedRow("En yüksek fren", value = TripFormat.g(peaks.brakeG))
            GroupedRow("En yüksek hızlanma", value = TripFormat.g(peaks.accelG))
            GroupedRow("En yüksek sol viraj", value = TripFormat.g(peaks.leftG))
            GroupedRow("En yüksek sağ viraj", value = TripFormat.g(peaks.rightG), divider = false)
            Row(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton("Sıfırla", onClick = c::resetGPeaks, primary = true)
                PillButton("Yeniden kalibre et", onClick = c::recalibrateG)
            }
        }
    }
}

@Composable
private fun GgDiagram(trail: List<GSample>, current: GSample?, modifier: Modifier) {
    val p = LocalApplePalette.current
    Canvas(modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val rMax = size.minDimension / 2f - 4f
        fun toPx(lat: Double, lon: Double): Offset {
            // Halkanın dışına taşanı kenara kıstır.
            val k = (rMax / G_MAX).toFloat()
            val x = (lat.coerceIn(-G_MAX, G_MAX) * k).toFloat()
            val y = (lon.coerceIn(-G_MAX, G_MAX) * k).toFloat()
            return Offset(center.x + x, center.y - y)
        }
        listOf(0.25, 0.5, 0.75, 1.0).forEach { g ->
            drawCircle(if (g == 1.0) p.secondaryLabel.copy(alpha = .5f) else p.separator, radius = (rMax * g / G_MAX).toFloat(), center = center, style = Stroke(1.5f))
        }
        drawLine(p.separator, Offset(center.x - rMax, center.y), Offset(center.x + rMax, center.y), 1.5f)
        drawLine(p.separator, Offset(center.x, center.y - rMax), Offset(center.x, center.y + rMax), 1.5f)
        if (current == null) return@Canvas
        val pts = trail.filter { it.longG != null }
        val n = pts.size
        pts.forEachIndexed { i, s ->
            val a = (i + 1f) / n
            drawCircle(p.blue.copy(alpha = 0.15f + 0.45f * a), radius = 3f + 3f * a, center = toPx(s.latG ?: 0.0, s.longG!!))
        }
        val lon = current.longG ?: 0.0
        val color = if (lon < -0.3) p.red else if (current.totalG > 0.4) p.orange else p.blue
        drawCircle(color, radius = 14f, center = toPx(current.latG ?: 0.0, lon))
    }
}
