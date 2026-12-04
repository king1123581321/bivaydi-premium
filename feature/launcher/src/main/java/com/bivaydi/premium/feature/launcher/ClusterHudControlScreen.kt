package com.bivaydi.premium.feature.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.Caption
import com.bivaydi.premium.core.ui.DiLinkColors
import com.bivaydi.premium.core.ui.GlassCard
import com.bivaydi.premium.core.ui.SectionTitle
import com.bivaydi.premium.core.vehicle.hud.HudBroadcaster
import com.bivaydi.premium.core.vehicle.hud.HudInstruction
import com.bivaydi.premium.core.vehicle.hud.Maneuver
import com.bivaydi.premium.core.vehicle.settings.AppSettings

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClusterHudControlScreen(
    manager: ClusterPresentationManager,
    settings: AppSettings,
    hud: HudBroadcaster,
    liveInstruction: HudInstruction?,
    projectedContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val layoutIdx by settings.clusterLayout.collectAsState()
    val profileIdx by settings.clusterProfile.collectAsState()
    val fps by settings.projectionFps.collectAsState()
    val mirror by settings.hudMirror.collectAsState()
    val broadcast by settings.hudBroadcastEnabled.collectAsState()
    val active by manager.active.collectAsState()
    val layout = ClusterLayout.entries.getOrElse(layoutIdx) { ClusterLayout.MAP }
    val profile = ClusterSizeProfile.entries.getOrElse(profileIdx) { ClusterSizeProfile.INCH_10_25 }

    var refreshKey by remember { mutableIntStateOf(0) }
    val displays = remember(refreshKey, layout) { manager.listDisplays(layout) }
    var testManeuver by rememberSaveable { mutableStateOf(Maneuver.RIGHT) }
    var sendStatus by remember { mutableStateOf<String?>(null) }
    val preview = liveInstruction ?: HudInstruction(testManeuver, 350, "Büyükdere Caddesi",
        if (testManeuver == Maneuver.ROUNDABOUT) 2 else null)

    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Gösterge paneli ekranları", Modifier.weight(1f))
                OutlinedButton(onClick = { refreshKey++ }) { Text("Yenile") }
            }
            Caption("Yerleşim")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ClusterLayout.entries.forEach { l ->
                    FilterChip(selected = l == layout, onClick = { settings.setClusterLayout(l.ordinal) }, label = { Text(l.label) })
                }
            }
            Caption("Boyut profili")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ClusterSizeProfile.entries.forEach { p ->
                    FilterChip(selected = p == profile, onClick = { settings.setClusterProfile(p.ordinal) }, label = { Text(p.label) })
                }
            }
            if (displays.isEmpty()) {
                Caption("İkincil ekran bulunamadı. Telefonda normaldir; araçta com.byd.containerservice ekranları burada listelenir.")
            }
            displays.forEach { d ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(DiLinkColors.Track).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("#${d.displayId}  ${d.name}", color = DiLinkColors.TextPrimary, fontSize = 14.sp)
                        Caption(
                            "${d.width}×${d.height}" +
                                (if (d.isPresentation) " · Presentation" else "") +
                                (if (d.rank <= 1) " · Önerilen" else ""),
                            color = if (d.rank <= 1) DiLinkColors.Green else DiLinkColors.TextSecondary,
                        )
                    }
                    Button(onClick = { manager.show(d.displayId, layout, profile, fps, projectedContent) }) { Text("Yansıt") }
                }
            }
            active?.let { r ->
                Caption(
                    when (r) {
                        is ShowResult.ViaPresentation -> "Yansıtılıyor (Presentation) → ekran #${r.displayId}"
                        is ShowResult.ViaActivity -> "Yansıtılıyor (setLaunchDisplayId) → ekran #${r.displayId}"
                        is ShowResult.Failed -> "Başarısız: ${r.message}"
                    },
                    color = if (r is ShowResult.Failed) DiLinkColors.Red else DiLinkColors.Green,
                )
                OutlinedButton(onClick = { manager.dismiss() }) { Text("Yansıtmayı durdur") }
            }
        }

        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Ön cam HUD önizleme", Modifier.weight(1f))
                Caption("Ayna (Mirror-X)")
                Switch(checked = mirror, onCheckedChange = settings::setHudMirror, modifier = Modifier.padding(start = 8.dp))
            }
            HudPreview(preview, mirror, Modifier.fillMaxWidth().aspectRatio(3f))
            if (liveInstruction == null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(Maneuver.LEFT, Maneuver.STRAIGHT, Maneuver.RIGHT, Maneuver.UTURN, Maneuver.ROUNDABOUT, Maneuver.ARRIVE).forEach { m ->
                        FilterChip(selected = m == testManeuver, onClick = { testManeuver = m }, label = { Text(m.label()) })
                    }
                }
            } else Caption("Aktif rotadan canlı talimat gösteriliyor.")
        }

        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("BYD HUD yayını (deneysel)", Modifier.weight(1f))
                Switch(checked = broadcast, onCheckedChange = settings::setHudBroadcastEnabled)
            }
            Caption("Alıcı ${HudBroadcaster.TARGET_PACKAGE}: " + if (hud.isReceiverInstalled()) "kurulu" else "bulunamadı")
            Caption(
                if (hud.extraKeys == null) "Extra anahtarları doğrulanmadığı için gönderim kapalı (uydurma anahtar kullanılmaz)."
                else "Extra anahtarları yapılandırılmış.",
                color = if (hud.extraKeys == null) DiLinkColors.Orange else DiLinkColors.Green,
            )
            OutlinedButton(enabled = broadcast, onClick = {
                sendStatus = when (val r = hud.send(preview)) {
                    HudBroadcaster.SendResult.Sent -> "Gönderildi"
                    HudBroadcaster.SendResult.NotConfigured -> "Yapılandırılmamış"
                    HudBroadcaster.SendResult.ReceiverMissing -> "Alıcı yok"
                    is HudBroadcaster.SendResult.Failed -> "Hata: ${r.message}"
                }
            }) { Text("Test talimatı gönder") }
            sendStatus?.let { Caption(it) }
        }
    }
}

fun Maneuver.label(): String = when (this) {
    Maneuver.STRAIGHT -> "Düz"
    Maneuver.LEFT -> "Sol"
    Maneuver.RIGHT -> "Sağ"
    Maneuver.SLIGHT_LEFT -> "Hafif sol"
    Maneuver.SLIGHT_RIGHT -> "Hafif sağ"
    Maneuver.SHARP_LEFT -> "Keskin sol"
    Maneuver.SHARP_RIGHT -> "Keskin sağ"
    Maneuver.UTURN -> "U dönüşü"
    Maneuver.ROUNDABOUT -> "Döner kavşak"
    Maneuver.ARRIVE -> "Varış"
}

fun formatDistance(m: Int): String = if (m >= 1000) "%.1f km".format(m / 1000f) else "${(m / 10) * 10} m"

/** Ön cama yansıyacak HUD: ayna modu açıkken yatay çevrilir (cam yansıması düzelir). */
@Composable
fun HudPreview(instruction: HudInstruction, mirror: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier.clip(RoundedCornerShape(18.dp)).background(Color.Black)
            .graphicsLayer { scaleX = if (mirror) -1f else 1f }
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ManeuverArrow(instruction.maneuver, instruction.roundaboutExit, Modifier.size(84.dp))
            Column {
                Text(formatDistance(instruction.distanceMeters), color = DiLinkColors.Green, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                Text(instruction.street, color = Color.White, fontSize = 18.sp, maxLines = 1)
            }
        }
    }
}

@Composable
fun ManeuverArrow(m: Maneuver, exit: Int?, modifier: Modifier = Modifier) {
    val color = DiLinkColors.Green
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) {
            val w = size.width
            val stroke = Stroke(w * 0.11f, cap = StrokeCap.Round)
            when (m) {
                Maneuver.ROUNDABOUT -> {
                    drawCircle(color, radius = w * 0.22f, style = Stroke(w * 0.08f))
                    drawLine(color, Offset(w / 2, w * 0.95f), Offset(w / 2, w * 0.72f), w * 0.1f, StrokeCap.Round)
                }
                Maneuver.ARRIVE -> drawCircle(color, radius = w * 0.18f)
                Maneuver.UTURN -> {
                    val p = Path().apply {
                        moveTo(w * 0.65f, w * 0.9f); lineTo(w * 0.65f, w * 0.4f)
                        cubicTo(w * 0.65f, w * 0.1f, w * 0.3f, w * 0.1f, w * 0.3f, w * 0.4f)
                        lineTo(w * 0.3f, w * 0.65f)
                    }
                    drawPath(p, color, style = stroke)
                    arrowHead(this, Offset(w * 0.3f, w * 0.75f), 180f, w, color)
                }
                else -> {
                    val angle = when (m) {
                        Maneuver.LEFT -> -90f; Maneuver.RIGHT -> 90f
                        Maneuver.SLIGHT_LEFT -> -45f; Maneuver.SLIGHT_RIGHT -> 45f
                        Maneuver.SHARP_LEFT -> -135f; Maneuver.SHARP_RIGHT -> 135f
                        else -> 0f
                    }
                    rotate(angle) {
                        drawLine(color, Offset(w / 2, w * 0.88f), Offset(w / 2, w * 0.25f), w * 0.11f, StrokeCap.Round)
                        arrowHead(this, Offset(w / 2, w * 0.15f), 0f, w, color)
                    }
                }
            }
        }
        if (m == Maneuver.ROUNDABOUT && exit != null) {
            Text("$exit", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
    }
}

private fun arrowHead(scope: androidx.compose.ui.graphics.drawscope.DrawScope, tip: Offset, rotation: Float, w: Float, color: Color) {
    with(scope) {
        rotate(rotation, pivot = tip) {
            val p = Path().apply {
                moveTo(tip.x, tip.y)
                lineTo(tip.x - w * 0.18f, tip.y + w * 0.2f)
                lineTo(tip.x + w * 0.18f, tip.y + w * 0.2f)
                close()
            }
            drawPath(p, color)
        }
    }
}
