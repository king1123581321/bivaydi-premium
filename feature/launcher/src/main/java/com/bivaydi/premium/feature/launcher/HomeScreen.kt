package com.bivaydi.premium.feature.launcher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.Caption
import com.bivaydi.premium.core.ui.DemoBadge
import com.bivaydi.premium.core.ui.DiLinkColors
import com.bivaydi.premium.core.ui.GlassCard
import com.bivaydi.premium.core.ui.ThemeConfig
import com.bivaydi.premium.core.ui.WidgetIds
import com.bivaydi.premium.core.vehicle.model.VehicleState
import kotlin.math.roundToInt

/** `ui_config.json`'daki widget sırasına göre çizilen CarPlay tarzı ana ekran. */
@Composable
fun HomeScreen(
    state: VehicleState,
    config: ThemeConfig,
    sentryArmed: Boolean,
    sentryEventCount: Int,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(260.dp),
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(config.enabledWidgetIds, key = { it }) { id ->
            val m = Modifier.fillMaxWidth().heightIn(min = 150.dp)
            when (id) {
                WidgetIds.SPEED -> GlassCard(m, onClick = { onOpen("cluster") }) {
                    Caption("Hız")
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("${state.displaySpeedKmh.roundToInt()}", fontSize = 56.sp, fontWeight = FontWeight.SemiBold, color = DiLinkColors.TextPrimary)
                        Text(" km/s", color = DiLinkColors.TextSecondary)
                    }
                    Caption(if (state.gps != null) "GPS canlı" else "GPS bekleniyor")
                }
                WidgetIds.BATTERY -> GlassCard(m, onClick = { onOpen("telemetry") }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Caption("Batarya", Modifier.weight(1f))
                        if (state.isDemo) DemoBadge()
                    }
                    Text(state.snapshot.socPercent?.let { "%${it.roundToInt()}" } ?: "—",
                        fontSize = 48.sp, fontWeight = FontWeight.SemiBold, color = DiLinkColors.Green)
                    Caption(state.snapshot.rangeKm?.let { "≈ ${it.roundToInt()} km menzil" } ?: "Menzil verisi yok")
                }
                WidgetIds.NAVIGATION -> GlassCard(m, onClick = { onOpen("navigation") }) {
                    Caption("Harita")
                    Text("OpenStreetMap", style = MaterialTheme.typography.titleLarge, color = DiLinkColors.TextPrimary)
                    Caption("Rota, şarj istasyonları, telefondan rota alma")
                }
                WidgetIds.TPMS -> GlassCard(m, onClick = { onOpen("telemetry") }) {
                    Caption("Lastik basıncı")
                    TpmsStrip(state.snapshot.tires)
                }
                WidgetIds.SENTRY -> GlassCard(m, onClick = { onOpen("sentry") }) {
                    Caption("Nöbetçi modu")
                    Text(if (sentryArmed) "Aktif" else "Kapalı", style = MaterialTheme.typography.titleLarge,
                        color = if (sentryArmed) DiLinkColors.Green else DiLinkColors.TextSecondary)
                    Caption("$sentryEventCount darbe kaydı")
                }
                WidgetIds.MEDIA -> GlassCard(m, onClick = { onOpen("media") }) {
                    Caption("Medya")
                    Text("YouTube · YT Music", style = MaterialTheme.typography.titleLarge, color = DiLinkColors.TextPrimary)
                    Caption("Video yalnızca park hâlinde")
                }
            }
        }
    }
}
