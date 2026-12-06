package com.bivaydi.premium.feature.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.CupertinoSwitch
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.camera.BlindSpotSide
import com.bivaydi.premium.core.vehicle.camera.CameraInfo
import com.bivaydi.premium.core.vehicle.camera.CameraRepository
import com.bivaydi.premium.core.vehicle.camera.CameraRotationStore
import com.bivaydi.premium.core.vehicle.camera.PreviewState
import com.bivaydi.premium.core.vehicle.settings.AppSettings

/**
 * "Kör nokta kamerası" ayar bölümü. DiLink'te hangi Camera2 kimliğinin hangi fiziksel kamera olduğu
 * doğrulanmadı; bu yüzden kullanıcı her taraf için kamerayı canlı önizlemeye bakarak kendisi seçer.
 */
@Composable
fun BlindSpotCameraSettings(settings: AppSettings, cameras: CameraRepository) {
    val p = LocalApplePalette.current
    val enabled by settings.blindSpotCameraEnabled.collectAsState()
    val leftId by settings.blindSpotLeftCameraId.collectAsState()
    val rightId by settings.blindSpotRightCameraId.collectAsState()
    val position by settings.blindSpotPosition.collectAsState()
    val onSignal by settings.blindSpotOnSignal.collectAsState()
    var picking by remember { mutableStateOf<BlindSpotSide?>(null) }
    var scanKey by remember { mutableIntStateOf(0) }
    val list = remember(scanKey) { cameras.cameras() }

    fun labelOf(id: String): String =
        if (id.isBlank()) "Seçilmedi" else list.firstOrNull { it.id == id }?.label ?: "#$id (bulunamadı)"

    GroupedSection(
        header = "Kör nokta kamerası",
        footer = "Aracın kendi kör nokta radarı (OverDrive üzerinden) uyarınca seçili kamera köşede açılır. " +
            "Sinyal seçeneği yalnız sinyal araçtan gerçekten okunabiliyorsa (CarPropertyManager; Tanılama'da görünür) çalışır. " +
            "Yalnız görüntü; araca komut gönderilmez.",
    ) {
        GroupedRow("Kör nokta kamerası", subtitle = "Radar uyarısında köşede yuvarlak canlı görüntü",
            icon = Icons.Rounded.Videocam, iconTint = p.green,
            trailing = { CupertinoSwitch(enabled, settings::setBlindSpotCameraEnabled) })
        GroupedRow("Sinyalde göster", subtitle = "Sinyal verilen tarafın kamerası (radar uyarısı yokken yeşil kenar)",
            trailing = { CupertinoSwitch(onSignal, settings::setBlindSpotOnSignal) })
        GroupedRow("Sol kamera", value = labelOf(leftId), icon = Icons.Rounded.CameraAlt, iconTint = p.blue,
            onClick = { picking = if (picking == BlindSpotSide.LEFT) null else BlindSpotSide.LEFT })
        if (picking == BlindSpotSide.LEFT) CameraPicker(list, leftId, settings::setBlindSpotLeftCameraId, { scanKey++ }, { picking = null })
        GroupedRow("Sağ kamera", value = labelOf(rightId), icon = Icons.Rounded.CameraAlt, iconTint = p.blue,
            onClick = { picking = if (picking == BlindSpotSide.RIGHT) null else BlindSpotSide.RIGHT })
        if (picking == BlindSpotSide.RIGHT) CameraPicker(list, rightId, settings::setBlindSpotRightCameraId, { scanKey++ }, { picking = null })
        GroupedRow("Pencere yeri", divider = false, trailing = {
            CupertinoSegmented(listOf("Sağ üst", "Sol üst"), position.coerceIn(0, 1), { settings.setBlindSpotPosition(it) })
        })
    }
}

/** Kamera listesi + seçilenin küçük canlı önizlemesi (≤ 320×180) + "Döndür". */
@Composable
private fun CameraPicker(
    list: List<CameraInfo>,
    selectedId: String,
    onSelect: (String) -> Unit,
    onRescan: () -> Unit,
    onDone: () -> Unit,
) {
    val p = LocalApplePalette.current
    val context = LocalContext.current
    val rotStore = remember { CameraRotationStore(context.applicationContext) }
    val selected = list.firstOrNull { it.id == selectedId }
    var rotation by remember(selectedId) { mutableIntStateOf(selected?.let { rotStore.get(it.id, it.sensorOrientation) } ?: 0) }

    Column(Modifier.background(p.fill.copy(alpha = p.fill.alpha * 0.5f))) {
        GroupedRow("Seçilmedi", subtitle = "Bu tarafta pencere açılmaz",
            icon = Icons.Rounded.VideocamOff, iconTint = p.gray,
            onClick = { onSelect("") },
            trailing = { if (selectedId.isBlank()) Icon(Icons.Rounded.Check, null, tint = p.blue) })
        if (list.isEmpty()) {
            GroupedRow("Camera2 kamera listesi boş",
                subtitle = "DiLink 5'te çevre kameraları üçüncü taraf uygulamalara kapalı olabilir. Yeniden taramak için dokunun.",
                onClick = onRescan)
        }
        list.forEach { cam ->
            GroupedRow(cam.label, subtitle = "Kimlik ${cam.id} · sensör ${cam.sensorOrientation}°",
                onClick = { onSelect(cam.id) },
                trailing = { if (cam.id == selectedId) Icon(Icons.Rounded.Check, null, tint = p.blue) })
        }
        Row(
            Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(320.dp, 180.dp).clip(RoundedCornerShape(16.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
                if (selected == null) {
                    Text("Önizleme için bir kamera seçin", style = textStyle(14.sp, FontWeight.Medium, Color.White.copy(alpha = 0.7f)),
                        textAlign = TextAlign.Center, modifier = Modifier.padding(16.dp))
                } else {
                    BlindSpotCameraView(selected.id, rotation, Modifier.size(320.dp, 180.dp), threadName = "blindspot-picker") { st ->
                        val msg = when (st) {
                            is PreviewState.Failed -> if (st.busy) "Kamera meşgul" else "Açılamadı: ${st.message}"
                            PreviewState.Opening -> "Açılıyor…"
                            else -> null
                        }
                        if (msg != null) Text(msg, style = textStyle(14.sp, FontWeight.Medium, Color.White),
                            textAlign = TextAlign.Center, modifier = Modifier.padding(16.dp))
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Görüntü hangi aynanın tarafını gösteriyor?", style = textStyle(14.sp, FontWeight.Normal, p.secondaryLabel))
                if (selected != null) PillButton("Döndür 90°", {
                    rotation = CameraRotationStore.normalize(rotation + 90)
                    rotStore.set(selected.id, rotation)
                })
                PillButton("Bitti", onDone, primary = true)
            }
        }
    }
}
