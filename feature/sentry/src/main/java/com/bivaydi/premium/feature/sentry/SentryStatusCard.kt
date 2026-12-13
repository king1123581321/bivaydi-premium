package com.bivaydi.premium.feature.sentry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.MinLabelSize
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.StatusDot
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.dashcam.DashcamActions
import com.bivaydi.premium.core.vehicle.dashcam.DashcamCoordinator
import com.bivaydi.premium.core.vehicle.dashcam.SentryActivity
import kotlinx.coroutines.flow.MutableStateFlow

/** Dışarıdan (ör. uyarı kartı "Olayı aç") Nöbetçi sekmesi isteği: 0 Canlı, 1 Olaylar, 2 Ayarlar. */
object SentryTabRequest {
    val pending = MutableStateFlow<Int?>(null)
}

/** Canlı sekmesinin üstünde: dashcam ve nöbetçinin şu anki durumu, dürüst kısa metinlerle. */
@Composable
fun SentryStatusCard(coordinator: DashcamCoordinator, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    val st by coordinator.status.collectAsState()
    val enabled by coordinator.settings.enabled.collectAsState()
    val mode by coordinator.settings.mode.collectAsState()
    val clip by coordinator.settings.clipLength.collectAsState()
    Column(modifier.fillMaxWidth().appleMaterial(p, 22.dp).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusDot(if (st.recordingWanted) p.red else p.gray, 12.dp)
            Text(
                "  Dashcam: " + when {
                    !enabled -> "kapalı"
                    st.recordingWanted -> "kayıt · ${mode.label.lowercase()} · ${clip.label} klipler"
                    else -> "beklemede (${mode.label.lowercase()} modu)"
                },
                style = textStyle(18.sp, FontWeight.SemiBold, p.label), modifier = Modifier.weight(1f), maxLines = 1,
            )
            PillButton("İşaretle", onClick = { DashcamActions.mark("ekran") }, primary = true)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            val c = when (st.sentry.activity) {
                SentryActivity.WATCHING -> p.green
                SentryActivity.OFF, SentryActivity.NOT_PARKED -> p.gray
                else -> p.orange
            }
            StatusDot(c, 12.dp)
            Text("  Nöbetçi: ${st.sentry.detail}", style = textStyle(16.sp, FontWeight.Medium, p.label), maxLines = 2)
        }
        val lines = listOfNotNull(
            if (st.parked) "Park hâlinde" else "Sürüşte",
            st.activeCameraId?.let { "kamera $it" },
            st.visionText.ifBlank { null },
            st.sessionNote,
            st.lastBrake?.let { "son sert fren ≈%.1f m/s²".format(it.decelMs2) },
        )
        Text(lines.joinToString(" · "), style = textStyle(MinLabelSize, FontWeight.Normal, p.secondaryLabel))
    }
}
