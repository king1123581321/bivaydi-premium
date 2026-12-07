package com.bivaydi.premium.feature.navigation.vision

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bivaydi.premium.core.ui.DiLinkColors
import com.bivaydi.premium.core.ui.MinLabelSize
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.SecondaryTouchTarget
import com.bivaydi.premium.core.ui.liquidGlass
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * AI çipine dokununca açılan küçük tanılama sayfası: durum, hızlandırıcı, model kaynağı, son hata nedeni,
 * kamera önizleme ölçümü ve son 10 olay (en yeni üstte) + "Yeniden dene". Yalnız okuma; araca komut yok.
 */
@Composable
fun AiDiagnosticsSheet(
    vision: VisionEngine,
    model: ModelState,
    status: AiStatus?,
    chipText: String,
    cameraSummary: String?,
    onDismiss: () -> Unit,
) {
    val events by vision.engine.eventLog.collectAsState()
    val tr = Locale("tr", "TR")
    val fmt = SimpleDateFormat("dd.MM HH:mm:ss", tr)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.widthIn(max = 680.dp).fillMaxWidth(0.9f).heightIn(max = 560.dp)
                .liquidGlass(28.dp).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("YZ TANILAMA", fontSize = MinLabelSize, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp, color = DiLinkColors.TextSecondary)
            Text(chipText, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = DiLinkColors.TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Line("Model", when (model) {
                    is ModelState.Ready -> "hazır · ${model.source.label}"
                    is ModelState.Downloading -> "indiriliyor" + if (model.progress >= 0) " %${model.progress}" else ""
                    is ModelState.Failed -> "yok · ${model.message}"
                    ModelState.Missing -> "yok"
                })
                status?.let { s ->
                    Line("Durum", buildString {
                        append(phaseLabel(s.phase))
                        s.accelerator?.let { append(" · ${it.label}") }
                        if (s.cpuOnly) append(" · kurtarma (yalnız CPU)")
                        if (s.fpsCap > 0) append(" · ≤ ${s.fpsCap} kare/sn")
                        if (s.lastInferenceMs > 0) append(" · son ${s.lastInferenceMs} ms")
                    })
                    s.lastError?.let { Line("Son hata", it, warn = true) }
                }
                cameraSummary?.let { Line("Kamera", it) }
                vision.lastFrameStats?.let { st ->
                    Line(
                        "Önizleme",
                        when (st.verdict) {
                            com.bivaydi.premium.core.vehicle.camera.FrameVerdict.CORRUPT -> "bozuk görünüyor"
                            com.bivaydi.premium.core.vehicle.camera.FrameVerdict.CLEAN -> "temiz"
                            com.bivaydi.premium.core.vehicle.camera.FrameVerdict.UNKNOWN -> "karanlık/düz (ölçülemedi)"
                        } + " · anizotropi %.1f · renk şeridi %.0f/%.0f".format(tr, st.anisotropy, st.chromaH, st.chromaV),
                        warn = st.verdict == com.bivaydi.premium.core.vehicle.camera.FrameVerdict.CORRUPT,
                    )
                }
            }
            Text("SON OLAYLAR", fontSize = MinLabelSize, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp, color = DiLinkColors.TextSecondary)
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (events.isEmpty()) {
                    Text("Kayıtlı olay yok.", fontSize = MinLabelSize, color = DiLinkColors.TextSecondary)
                }
                events.asReversed().forEach { e ->
                    val problem = e.kind != AiEventKind.INFO && e.kind != AiEventKind.RETRY
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(fmt.format(Date(e.wallMs)), fontSize = MinLabelSize, color = DiLinkColors.TextSecondary, maxLines = 1)
                        Text(
                            "${e.kind.label}: ${e.message}", fontSize = MinLabelSize,
                            color = if (problem) DiLinkColors.Orange else DiLinkColors.TextPrimary,
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PillButton("Kapat", onClick = onDismiss, modifier = Modifier.height(SecondaryTouchTarget))
                PillButton(
                    "Yeniden dene", primary = true,
                    onClick = { vision.engine.retryNow(); onDismiss() },
                    modifier = Modifier.height(SecondaryTouchTarget),
                )
            }
        }
    }
}

@Composable
private fun Line(label: String, value: String, warn: Boolean = false) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, fontSize = MinLabelSize, color = DiLinkColors.TextSecondary, maxLines = 1, modifier = Modifier.width(96.dp))
        Text(value, fontSize = MinLabelSize, color = if (warn) DiLinkColors.Orange else DiLinkColors.TextPrimary)
    }
}

private fun phaseLabel(p: AiPhase): String = when (p) {
    AiPhase.IDLE -> "boşta"
    AiPhase.WAITING_MODEL -> "model bekleniyor"
    AiPhase.STARTING -> "başlatılıyor"
    AiPhase.RUNNING -> "çalışıyor"
    AiPhase.PAUSED_THERMAL -> "ısı koruması (duraklatıldı)"
    AiPhase.PAUSED_MEMORY -> "bellek az (duraklatıldı)"
    AiPhase.RECOVERING -> "yeniden başlatılıyor"
    AiPhase.DISABLED -> "devre dışı (otomatik yeniden deneme planlı)"
}
