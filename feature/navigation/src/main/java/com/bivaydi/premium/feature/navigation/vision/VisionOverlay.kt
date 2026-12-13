package com.bivaydi.premium.feature.navigation.vision

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.DiLinkColors
import com.bivaydi.premium.core.ui.TabularDigits
import com.bivaydi.premium.core.ui.liquidGlass
import kotlin.math.roundToInt

private const val NEAR_M = 15f
private const val FAR_M = 40f

/** Kutu/etiket tonu: önde + yakın → turuncu, uzak/bilinmiyor → gri, diğer → yumuşak beyaz. Alarm/ses yok. */
private fun toneFor(d: Detection): Color {
    val dist = d.distanceM
    return when {
        dist != null && d.aheadInLane && dist < NEAR_M -> DiLinkColors.Orange
        dist == null || dist > FAR_M -> DiLinkColors.TextSecondary
        else -> Color.White.copy(alpha = 0.85f)
    }
}

/**
 * Algılanan araç/yayaların çevresine ince yuvarlatılmış kutular ve "≈ 23 m" etiketleri; algılanan şerit
 * çizgileri soluk kesikli çizgi. Mesafeler tek kameradan TAHMİNDİR ("≈"); güvenlik uyarısı değildir.
 */
@Composable
fun VisionOverlay(result: VisionResult, modifier: Modifier = Modifier, leadAlert: Boolean = false) {
    if (!result.running) return
    // Takip mesafesi uyarısı etkinken öndeki araç (şeritte, mesafesi bilinen en yakın) turuncu.
    val lead = if (leadAlert) result.detections.filter { it.aheadInLane && it.distanceM != null }.minByOrNull { it.distanceM ?: Float.MAX_VALUE } else null
    fun toneOf(d: Detection): Color = if (lead != null && d === lead) DiLinkColors.Orange else toneFor(d)
    BoxWithConstraints(modifier) {
        val wPx = constraints.maxWidth.toFloat()
        val hPx = constraints.maxHeight.toFloat()
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 1.5.dp.toPx()
            val corner = CornerRadius(8.dp.toPx(), 8.dp.toPx())
            for (d in result.detections) {
                val b = d.box
                val tone = toneOf(d)
                drawRoundRect(
                    color = tone.copy(alpha = if (tone == DiLinkColors.Orange) 0.95f else 0.7f),
                    topLeft = Offset(b.left * size.width, b.top * size.height),
                    size = Size(b.width * size.width, b.height * size.height),
                    cornerRadius = corner,
                    style = Stroke(stroke),
                )
            }
            if (result.laneConfidence >= 0.35f) {
                val a = (0.15f + 0.35f * result.laneConfidence).coerceAtMost(0.5f)
                for (line in listOf(result.laneLeft, result.laneRight)) {
                    if (line.size < 2) continue
                    val p = Path().apply {
                        moveTo(line[0].x * size.width, line[0].y * size.height)
                        for (i in 1 until line.size) lineTo(line[i].x * size.width, line[i].y * size.height)
                    }
                    drawPath(p, Color.White.copy(alpha = a), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                }
            }
        }
        for (d in result.detections.filter { it.distanceM != null }) {
            val dist = d.distanceM ?: 0f
            val tone = toneOf(d)
            val x = (d.box.left * wPx).roundToInt()
            val y = (d.box.top * hPx).roundToInt()
            Text(
                "≈ ${dist.roundToInt()} m",
                style = TabularDigits,
                fontSize = 12.sp,
                color = if (tone == DiLinkColors.Orange) Color.Black else Color.White,
                modifier = Modifier
                    .offset { IntOffset(x, (y - 24.dp.roundToPx()).coerceAtLeast(0)) }
                    .background(tone.copy(alpha = if (tone == DiLinkColors.Orange) 0.92f else 0.55f), RoundedCornerShape(50))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
    }
}

/**
 * Küçük durum çipi: "AI: model indiriliyor %…" / "AI: 4 araç · 31 ms · GPU" / "AI: ısı koruması 4 fps · 2 araç" /
 * "AI: devre dışı (hata) · 2 dk sonra yeniden" / "AI: kapalı (model yok)". Metin [AiStatusText.chip]'te (birim test edilir).
 * Isı/bellek koruması ve hata durumları turuncu, diğerleri gri.
 * [diagnostics] verilirse çipe dokununca tanılama sayfası ([AiDiagnosticsSheet]) açılır: gerçek hata nedeni,
 * son 10 olay ve "Yeniden dene". Dokunma alanı görünmez biçimde ≥56dp yüksekliğe genişletilir (çip yerinde kalır).
 */
@Composable
fun VisionStatusChip(
    model: ModelState,
    result: VisionResult,
    cameraLive: Boolean,
    modifier: Modifier = Modifier,
    status: AiStatus? = null,
    diagnostics: VisionEngine? = null,
    cameraSummary: String? = null,
) {
    // Devre dışıyken kalan yeniden deneme süresi dakikada bir yenilenir.
    var now by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    val disabled = status?.phase == AiPhase.DISABLED
    LaunchedEffect(disabled, status?.retryAtMs) {
        now = android.os.SystemClock.elapsedRealtime()
        while (disabled) { kotlinx.coroutines.delay(15_000); now = android.os.SystemClock.elapsedRealtime() }
    }
    val text = AiStatusText.chip(model, result, cameraLive, status, now)
    val warn = (model is ModelState.Failed) || status != null && model is ModelState.Ready && (
        status.thermalLimited || status.phase == AiPhase.DISABLED ||
            status.phase == AiPhase.PAUSED_THERMAL || status.phase == AiPhase.PAUSED_MEMORY
        )
    var open by remember { mutableStateOf(false) }
    Box(
        modifier
            .heightIn(min = com.bivaydi.premium.core.ui.SecondaryTouchTarget)
            .then(if (diagnostics != null) Modifier.clickable(onClickLabel = "YZ tanılama") { open = true } else Modifier),
        contentAlignment = Alignment.BottomStart,
    ) {
        val reason = AiStatusText.reasonLine(model, status)
        androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp)) {
            Text(
                text,
                fontSize = com.bivaydi.premium.core.ui.MinLabelSize,
                fontWeight = FontWeight.Medium,
                color = if (warn) DiLinkColors.Orange else DiLinkColors.TextSecondary,
                // Tek satır: sol altta alt çubuğun üstünde durur, uzun durum metni üç noktayla biter (taşma / üst üste binme yok).
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.liquidGlass(10.dp).padding(horizontal = 9.dp, vertical = 4.dp),
            )
            // Hata nedeni + yığın özeti (tek satır): sürücü ekran fotoğrafıyla iletebilsin; tamamı dokununca tanılamada.
            if (reason != null) Text(
                reason,
                fontSize = com.bivaydi.premium.core.ui.MinLabelSize,
                color = DiLinkColors.TextSecondary,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.liquidGlass(10.dp).padding(horizontal = 9.dp, vertical = 3.dp),
            )
        }
    }
    if (open && diagnostics != null) {
        AiDiagnosticsSheet(diagnostics, model, status, chipText = text, cameraSummary = cameraSummary, onDismiss = { open = false })
    }
}
