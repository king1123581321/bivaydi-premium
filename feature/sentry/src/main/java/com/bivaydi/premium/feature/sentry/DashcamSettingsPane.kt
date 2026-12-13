package com.bivaydi.premium.feature.sentry

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.CupertinoSwitch
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.MinLabelSize
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.camera.CameraRepository
import com.bivaydi.premium.core.vehicle.dashcam.ClipLength
import com.bivaydi.premium.core.vehicle.dashcam.ClipSizing
import com.bivaydi.premium.core.vehicle.dashcam.DashcamCoordinator
import com.bivaydi.premium.core.vehicle.dashcam.RecordMode
import com.bivaydi.premium.core.vehicle.dashcam.SentryLabel
import com.bivaydi.premium.core.vehicle.dashcam.StorageText

/**
 * Dashcam + Nöbetçi ayarları (Türkçe). İzinler ve depolama açıkça gösterilir; doğrulanmamış veriyle çalışan
 * korumalar (batarya) bunu söyler. Yalnız uygulama içi kayıt; araca hiçbir komut yok.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashcamSettingsPane(coordinator: DashcamCoordinator, cameras: CameraRepository, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val s = coordinator.settings
    val enabled by s.enabled.collectAsState()
    val mode by s.mode.collectAsState()
    val clip by s.clipLength.collectAsState()
    val quota by s.quotaGb.collectAsState()
    val autoProtect by s.autoProtectHardBrake.collectAsState()
    val brakeSens by s.brakeSensitivity.collectAsState()
    val selected by s.cameras.collectAsState()
    val vision by s.sentryVision.collectAsState()
    val labels by s.sentryLabels.collectAsState()
    val phone by s.notifyPhone.collectAsState()
    val radius by s.safeRadiusM.collectAsState()
    val home by s.safeAtHome.collectAsState()
    val work by s.safeAtWork.collectAsState()
    val soc by s.socThreshold.collectAsState()
    val hours by s.unverifiedMaxHours.collectAsState()
    val storage by coordinator.storage.collectAsState()
    val status by coordinator.status.collectAsState()
    val camList = remember { cameras.cameras() }
    val camGranted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    val locGranted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    Column(modifier, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        // ---- İzinler
        GroupedSection("İzinler", footer = "Kayıtlar paylaşılan Filmler klasörüne yazılır; depolama izni gerekmez (Android 10+ kuralları).") {
            GroupedRow("Kamera", if (camGranted) "Verildi" else "Verilmedi: dashcam ve nöbetçi görüntüsü çalışmaz",
                Icons.Rounded.CameraAlt, if (camGranted) p.green else p.orange, value = if (camGranted) "Tamam" else "Eksik")
            GroupedRow("Konum", if (locGranted) "Güvenli yer (ev/iş) denetimi için" else "Verilmedi: güvenli yer denetlenemez, nöbetçi her yerde çalışır",
                Icons.Rounded.Home, if (locGranted) p.green else p.orange, value = if (locGranted) "Tamam" else "Eksik", divider = false)
        }

        // ---- Depolama
        GroupedSection("Depolama", footer = storage.warning) {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${StorageText.bytes(storage.usedBytes)} / ${quota} GB", style = textStyle(20.sp, FontWeight.SemiBold, p.label), modifier = Modifier.weight(1f))
                    storage.freeBytes?.let { Text("Cihazda boş ${StorageText.bytes(it)}", style = textStyle(MinLabelSize, FontWeight.Medium, p.secondaryLabel)) }
                }
                val q = quota.toLong() * 1024 * 1024 * 1024
                StorageBar(StorageText.fraction(storage.usedBytes - storage.protectedBytes, q), StorageText.fraction(storage.protectedBytes, q))
                Text(
                    "${storage.clipCount} klip · ${storage.protectedCount} korunan (${StorageText.bytes(storage.protectedBytes)}) · ≈${StorageText.minutesFor(q, ClipSizing.bitRateFor(1280, 720, false))} dk kayıt sığar",
                    style = textStyle(MinLabelSize, FontWeight.Normal, p.secondaryLabel),
                )
            }
            GroupedRow("Klasör", if (storage.shared) "BYD dosya yöneticisi ve galeri görür" else "Paylaşılan klasöre yazılamadı: uygulama klasörü (dosya yöneticisi göremeyebilir)",
                Icons.Rounded.Folder, if (storage.shared) p.blue else p.orange, value = null)
            Text(storage.locationText, style = textStyle(MinLabelSize, FontWeight.Medium, p.secondaryLabel), modifier = Modifier.padding(start = 66.dp, end = 18.dp, bottom = 12.dp))
            LabeledSlider("Döngüsel kota: $quota GB", quota.toFloat(), 1f..64f) { s.setQuotaGb(it.toInt()) }
        }

        // ---- Dashcam
        GroupedSection("Dashcam", footer = "Klip süresi dosya boyutundan hesaplanır (≈). Kota dolunca en eski korunmayan klip silinir; korunan klipler silinmez.") {
            GroupedRow("Dashcam kaydı", if (status.recordingWanted) "Kayıt kuralı şu an karşılanıyor" else "Kural şu an kayıt istemiyor",
                Icons.Rounded.Videocam, p.red, trailing = { CupertinoSwitch(enabled, s::setEnabled) })
            SegRow("Kayıt modu", RecordMode.entries.map { it.label }, RecordMode.entries.indexOf(mode)) { s.setMode(RecordMode.entries[it]) }
            SegRow("Klip uzunluğu", ClipLength.entries.map { it.label }, ClipLength.entries.indexOf(clip)) { s.setClipLength(ClipLength.entries[it]) }
            Text(
                if (status.gearTrusted) "Park algısı: vites okunuyor (P = park)." else "Park algısı: vites doğrulanmadı; GPS hızı 1 dk durağansa park sayılır.",
                style = textStyle(MinLabelSize, FontWeight.Normal, p.secondaryLabel), modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
            )
            GroupedRow("Sert frende otomatik koru", "Hız düşüşü ya da ivmeölçer; o anki klip ve öncesi korunur",
                Icons.Rounded.Speed, p.orange, trailing = { CupertinoSwitch(autoProtect, s::setAutoProtectHardBrake) })
            LabeledSlider("Fren eşiği ≈${"%.1f".format(8f - 4f * brakeSens)} m/s² (sağ = daha hassas)", brakeSens, 0f..1f, s::setBrakeSensitivity)
        }

        // ---- Kameralar
        GroupedSection("Kameralar", footer = status.cameraText.ifBlank { null }) {
            if (camList.isEmpty()) {
                Text("Camera2 ile erişilebilen kamera yok. Araç kameraları sistem tarafından tutuluyor olabilir.",
                    style = textStyle(15.sp, FontWeight.Normal, p.orange), modifier = Modifier.padding(18.dp))
            } else {
                Text("Sıra: ilk seçilen birincil (sürüş kaydı). En çok 4.", style = textStyle(MinLabelSize, FontWeight.Normal, p.secondaryLabel),
                    modifier = Modifier.padding(start = 18.dp, top = 12.dp))
                FlowRow(Modifier.padding(18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    camList.forEach { c ->
                        val idx = selected.indexOf(c.id)
                        Chip(if (idx >= 0) "${idx + 1}. ${c.label}" else c.label, idx >= 0) {
                            s.setCameras(if (idx >= 0) selected - c.id else selected + c.id)
                        }
                    }
                }
            }
        }

        // ---- Nöbetçi
        GroupedSection("Nöbetçi", footer = "Algılama cihaz üstünde (çevrimdışı) yapılır. Park etmiş komşu araçlar ilk saniyelerde arka plan sayılır; yalnız yeni gelen kişi/hayvan/araç uyarı üretir.") {
            GroupedRow("Kamerayla algıla", status.sentry.detail, Icons.Rounded.Shield, p.indigo, trailing = { CupertinoSwitch(vision, s::setSentryVision) })
            Text("Uyarı verilecek olanlar", style = textStyle(MinLabelSize, FontWeight.Medium, p.secondaryLabel), modifier = Modifier.padding(start = 18.dp, top = 10.dp))
            FlowRow(Modifier.padding(18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SentryLabel.entries.forEach { l ->
                    val on = l in labels
                    Chip(l.label, on) { s.setSentryLabels(if (on) labels - l else labels + l) }
                }
            }
            GroupedRow("Telefona bildir (CarLink)", "Bağlantı açıksa yalnız olay bilgisi ve küçük kare gider; video gitmez",
                Icons.Rounded.PhoneIphone, p.blue, trailing = { CupertinoSwitch(phone, s::setNotifyPhone) }, divider = false)
        }

        GroupedSection("Güvenli yerler", footer = "Ev/iş konumu Ayarlar › Kayıtlı yerler'den gelir. Bu yerlerde nöbetçi çalışmaz (darbe algısı sürer).") {
            GroupedRow("Evde çalışmasın", null, Icons.Rounded.Home, p.green, trailing = { CupertinoSwitch(home, s::setSafeAtHome) })
            GroupedRow("İşte çalışmasın", null, Icons.Rounded.Work, p.teal, trailing = { CupertinoSwitch(work, s::setSafeAtWork) })
            LabeledSlider("Yarıçap: $radius m", radius.toFloat(), 50f..1000f) { s.setSafeRadiusM((it / 10f).toInt() * 10) }
        }

        GroupedSection("Batarya koruması", footer = "Araç pil yüzdesi doğrulanamıyorsa (demo/okunamıyor) koruma süreyle sınırlanır: nöbetçi en çok seçilen saat kadar çalışır.") {
            GroupedRow("Pil eşiği", "Bunun altında kamera ve YZ durur", Icons.Rounded.BatteryAlert, p.orange, value = "%$soc")
            LabeledSlider("Eşik: %$soc", soc.toFloat(), 5f..60f) { s.setSocThreshold(it.toInt()) }
            LabeledSlider("Pil okunamıyorsa en çok $hours sa", hours.toFloat(), 1f..24f) { s.setUnverifiedMaxHours(it.toInt()) }
        }
        Row(Modifier.padding(start = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.Icon(Icons.Rounded.Pets, null, tint = p.tertiaryLabel)
            Text("  Hayvan algısı modelin COCO hayvan sınıflarından gelir; küçük/uzak hayvanlar kaçabilir.", style = textStyle(MinLabelSize, FontWeight.Normal, p.tertiaryLabel))
        }
    }
}

@Composable
private fun SegRow(title: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val p = LocalApplePalette.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = textStyle(17.sp, FontWeight.Medium, p.label), modifier = Modifier.weight(1f))
        CupertinoSegmented(options, selected, onSelect)
    }
}

@Composable
private fun LabeledSlider(title: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    val p = LocalApplePalette.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp)) {
        Text(title, style = textStyle(15.sp, FontWeight.Medium, p.secondaryLabel))
        Slider(value = value.coerceIn(range), onValueChange = onChange, valueRange = range, modifier = Modifier.height(48.dp))
    }
}

@Composable
internal fun Chip(label: String, on: Boolean, onClick: () -> Unit) {
    val p = LocalApplePalette.current
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (on) p.blue else p.fill)
            .clickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = textStyle(15.sp, FontWeight.SemiBold, if (on) androidx.compose.ui.graphics.Color.White else p.label), maxLines = 1)
    }
}

/** Kota çubuğu: mavi = döngüsel klipler, turuncu = korunan. */
@Composable
private fun StorageBar(loop: Float, protectedPart: Float) {
    val p = LocalApplePalette.current
    Row(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp)).background(p.fill)) {
        if (protectedPart > 0f) Box(Modifier.fillMaxHeight().weight(protectedPart.coerceAtLeast(0.001f)).background(p.orange))
        if (loop > 0f) Box(Modifier.fillMaxHeight().weight(loop.coerceAtLeast(0.001f)).background(p.blue))
        val rest = (1f - loop - protectedPart).coerceAtLeast(0f)
        if (rest > 0f) Box(Modifier.fillMaxHeight().weight(rest))
    }
}
