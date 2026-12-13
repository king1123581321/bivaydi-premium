package com.bivaydi.premium.feature.sentry

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.IconTile
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.StatusBadge
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.dashcam.DashcamCoordinator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Araç ekranında nöbetçi uyarısı (üstte, cam kart, kırmızı ince çerçeve). 60 sn sonra kendiliğinden kalkar.
 * [onOpen] olay listesine götürür.
 */
@Composable
fun SentryAlertBanner(coordinator: DashcamCoordinator, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    val alert by coordinator.alert.collectAsState()
    AnimatedVisibility(alert != null, modifier, enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it }) {
        val e = alert?.event ?: return@AnimatedVisibility
        val shape = RoundedCornerShape(26.dp)
        Row(
            Modifier.widthIn(max = 720.dp).appleMaterial(p, 26.dp).border(2.dp, p.red.copy(alpha = 0.8f), shape)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            IconTile(Icons.Rounded.Shield, p.red, 48.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Nöbetçi uyarısı", style = textStyle(20.sp, FontWeight.SemiBold, p.label), maxLines = 1)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    e.labels.forEach { StatusBadge(it.label, labelColor(it)) }
                    Text(
                        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(e.timeMs)) + (e.cameraId?.let { " · kamera $it" } ?: ""),
                        style = textStyle(15.sp, FontWeight.Medium, p.secondaryLabel), maxLines = 1,
                    )
                }
            }
            PillButton("Olayı aç", onClick = { coordinator.dismissAlert(); onOpen() }, primary = true)
            PillButton("Tamam", onClick = coordinator::dismissAlert)
        }
    }
}
