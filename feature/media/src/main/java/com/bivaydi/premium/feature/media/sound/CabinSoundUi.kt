package com.bivaydi.premium.feature.media.sound

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.CupertinoSlider
import com.bivaydi.premium.core.ui.CupertinoSwitch
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.model.VehicleState
import kotlin.math.roundToInt

/** Ayarlar sayfasındaki açıklama (değiştirilirse sahibine sorulmalı). */
const val CABIN_SOUND_FOOTER = "Yalnız araç içinde, medya sesinden çalar; dışarıdaki yaya uyarı sesi değişmez."

/**
 * "Ses ve Medya" altındaki Kabin sesi bölümü: aç/kapat (varsayılan kapalı), paket, ses düzeyi, medya çalarken
 * davranış, yalnız sürüşte çal ve P'de gaz/fren kaydırıcılı deneme. Hiçbir satır araca yazmaz.
 */
@Composable
fun CabinSoundSettingsSection(controller: CabinSoundController, state: VehicleState, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    val s = controller.settings
    val enabled by s.enabled.collectAsStateWithLifecycle()
    val pack by s.pack.collectAsStateWithLifecycle()
    val volume by s.volume.collectAsStateWithLifecycle()
    val mediaMode by s.mediaMode.collectAsStateWithLifecycle()
    val onlyDriving by s.onlyWhileDriving.collectAsStateWithLifecycle()
    val preview by controller.preview.collectAsStateWithLifecycle()
    val canPreview = controller.previewAllowed(state)

    GroupedSection(header = "Ses ve Medya · Kabin sesi", footer = CABIN_SOUND_FOOTER, modifier = modifier) {
        GroupedRow(
            "Kabin ses paketi", subtitle = if (enabled) pack.title else "Kapalı (varsayılan)",
            icon = Icons.Rounded.GraphicEq, iconTint = p.purple,
            trailing = { CupertinoSwitch(enabled, s::setEnabled) },
        )
        CabinSoundPack.entries.forEach { option ->
            GroupedRow(
                option.title, subtitle = option.blurb,
                onClick = { s.setPack(option) },
                trailing = {
                    if (option == pack) Icon(Icons.Rounded.Check, "Seçili", tint = p.blue, modifier = Modifier.size(24.dp))
                },
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(Icons.Rounded.VolumeUp, null, tint = p.secondaryLabel, modifier = Modifier.size(24.dp))
            CupertinoSlider(
                volume, { s.setVolume(it, persist = false) }, 0f..1f,
                modifier = Modifier.weight(1f), onFinished = { s.setVolume(s.volume.value) },
            )
            Text("%${(volume * 100).roundToInt()}", style = textStyle(16.sp, FontWeight.Medium, p.secondaryLabel), modifier = Modifier.width(52.dp))
        }
        GroupedRow("Medya çalarken", icon = Icons.Rounded.MusicNote, iconTint = p.pink, divider = false)
        CupertinoSegmented(
            MediaMixMode.entries.map { it.label }, mediaMode.ordinal, { s.setMediaMode(MediaMixMode.entries[it]) },
            modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 12.dp),
        )
        GroupedRow(
            "Yalnız sürüşte çal", subtitle = "Kapalıysa P'de de hafif rölanti tonu çalar",
            icon = Icons.Rounded.Speed, iconTint = p.orange,
            trailing = { CupertinoSwitch(onlyDriving, s::setOnlyWhileDriving) },
        )
        GroupedRow(
            "Dene", subtitle = if (canPreview) "Gaz/fren kaydırıcılarıyla sanal hızlanma" else "Yalnız P'de (park) denenebilir",
            divider = preview != null,
            trailing = {
                if (preview == null) PillButton("Dinle", { controller.startPreview() }, primary = true, enabled = canPreview)
                else PillButton("Durdur", { controller.stopPreview() })
            },
        )
        preview?.let { CabinSoundPreviewPanel(controller, it) }
    }
}

/** Sanal pedallar: bırakınca sıfıra döner. Ekrandan çıkınca deneme kapanır. */
@Composable
private fun CabinSoundPreviewPanel(controller: CabinSoundController, pv: CabinSoundPreview) {
    val p = LocalApplePalette.current
    var throttle by remember { mutableFloatStateOf(0f) }
    var brake by remember { mutableFloatStateOf(0f) }
    DisposableEffect(Unit) { onDispose { controller.stopPreview() } }

    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${pv.speedKmh.roundToInt()}", style = textStyle(44.sp, FontWeight.SemiBold, p.label))
            Text("km/s (sanal)", style = textStyle(15.sp, FontWeight.Medium, p.secondaryLabel), modifier = Modifier.padding(bottom = 8.dp))
            Text(
                when {
                    pv.load > 0.05f -> "Hızlanıyor"
                    pv.load < -0.05f -> "Yavaşlıyor"
                    else -> "Sabit"
                },
                style = textStyle(15.sp, FontWeight.Medium, if (pv.load < -0.05f) p.green else p.blue),
                modifier = Modifier.padding(bottom = 8.dp, start = 8.dp),
            )
        }
        PedalRow("Gaz", throttle) { throttle = it; controller.setPedals(throttle, brake) }
        PedalRow("Fren", brake) { brake = it; controller.setPedals(throttle, brake) }
    }
}

@Composable
private fun PedalRow(label: String, value: Float, onChange: (Float) -> Unit) {
    val p = LocalApplePalette.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(label, style = textStyle(16.sp, FontWeight.Medium, p.label), modifier = Modifier.width(52.dp))
        CupertinoSlider(value, onChange, 0f..1f, modifier = Modifier.weight(1f), onFinished = { onChange(0f) })
    }
}
