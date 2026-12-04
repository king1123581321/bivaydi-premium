package com.bivaydi.premium.feature.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bivaydi.premium.core.ui.Caption
import com.bivaydi.premium.core.ui.DiLinkColors
import com.bivaydi.premium.core.ui.GlassCard
import com.bivaydi.premium.core.ui.SectionTitle
import com.bivaydi.premium.core.vehicle.net.ConnectivityDiagnostics
import com.bivaydi.premium.core.vehicle.net.ConnectivityReport
import com.bivaydi.premium.core.vehicle.net.MdnsDiagnosticsScanner
import com.bivaydi.premium.core.vehicle.net.MdnsScanState
import com.bivaydi.premium.core.vehicle.settings.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ExternalApp(val packageName: String, val label: String)

private val PROJECTION_HINTS = listOf("diplay", "diauto", "carplay", "carlink", "autokit", "zlink", "android.auto")

/** Kurulu ve başlatılabilir projeksiyon uygulamaları (paket adından sezgisel; <queries> MAIN/LAUNCHER ile). */
fun findProjectionApps(context: Context): List<ExternalApp> {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return runCatching {
        pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { (pkg, label) -> PROJECTION_HINTS.any { h -> pkg.contains(h, true) || label.contains(h, true) } }
            .distinctBy { it.first }
            .map { ExternalApp(it.first, it.second) }
    }.getOrDefault(emptyList())
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CarPlayBridgeScreen(
    diagnostics: ConnectivityDiagnostics,
    mdns: MdnsDiagnosticsScanner,
    settings: AppSettings,
    hevcEncoderAvailable: Boolean,
    onMirrorToCluster: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    var report by remember { mutableStateOf<ConnectivityReport?>(null) }
    LaunchedEffect(refresh) { report = withContext(Dispatchers.IO) { diagnostics.snapshot() } }

    var scanning by remember { mutableStateOf(false) }
    var scan by remember { mutableStateOf(MdnsScanState(emptyList(), emptyList())) }
    LaunchedEffect(scanning) { if (scanning) mdns.scan().collect { scan = it } }

    val apps = remember(refresh) { findProjectionApps(context) }
    val fps by settings.projectionFps.collectAsState()
    val hevc by settings.preferHevc.collectAsState()

    fun open(intent: Intent) = runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassCard(Modifier.fillMaxWidth()) {
            SectionTitle("CarPlay & DiPlay merkezi")
            Caption(
                "Bu ekran gerçek bağlantı teşhisi yapar ve kuruluysa harici projeksiyon uygulamasını başlatır. " +
                    "CarPlay/AirPlay protokolü (Apple MFi) bu uygulamada uygulanmaz.",
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onMirrorToCluster) { Text("Göstergeye Yansıt") }
                OutlinedButton(onClick = { refresh++ }) { Text("Yenile") }
            }
        }

        GlassCard(Modifier.fillMaxWidth()) {
            SectionTitle("Bağlantılar")
            val r = report
            if (r == null) Caption("Okunuyor…") else {
                Caption("Aktif ağ: ${r.activeTransport}")
                Caption(
                    "Wi-Fi: " + (if (r.wifiEnabled) "açık" else "kapalı") +
                        (r.wifiSsid?.let { " · $it" } ?: "") +
                        (r.wifiRssi?.let { " · $it dBm" } ?: "") +
                        (r.wifiLinkMbps?.let { " · $it Mbps" } ?: "") +
                        (r.wifiFrequencyMhz?.let { " · ${if (it > 4900) "5 GHz" else "2.4 GHz"}" } ?: ""),
                )
                Caption(
                    "Hotspot: " + if (r.hotspotLikelyActive) "büyük olasılıkla açık (ap/swlan arayüzü var)" else "arayüz görünmüyor",
                    color = if (r.hotspotLikelyActive) DiLinkColors.Green else DiLinkColors.TextSecondary,
                )
                r.addresses.forEach { Caption("  ${it.iface}: ${it.address}") }
                Caption("Bluetooth: " + when (r.bluetoothEnabled) { true -> "açık"; false -> "kapalı"; null -> "yok" })
                r.bondedBluetooth.forEach { Caption("  • $it") }
                Caption("USB cihazları: " + if (r.usbDevices.isEmpty()) "yok" else "")
                r.usbDevices.forEach { Caption("  • $it") }
                if (r.usbAccessories.isNotEmpty()) Caption("USB aksesuar: " + r.usbAccessories.joinToString())
                Caption("USB/şarj akımı: " + (r.batteryCurrentMa?.let { "$it mA" } ?: "bu cihaz bildirmiyor"))
                r.notes.forEach { Caption(it, color = DiLinkColors.Orange) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { open(Intent(Settings.ACTION_WIFI_SETTINGS)) }) { Text("Wi-Fi") }
                OutlinedButton(onClick = { open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }) { Text("Bluetooth") }
                OutlinedButton(onClick = {
                    val tether = Intent().setClassName("com.android.settings", "com.android.settings.TetherSettings")
                    if (open(tether).isFailure) open(Intent(Settings.ACTION_WIRELESS_SETTINGS))
                }) { Text("Hotspot") }
            }
        }

        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("mDNS keşfi (AirPlay/RAOP/Cast)", Modifier.weight(1f))
                Switch(checked = scanning, onCheckedChange = { scanning = it })
            }
            if (scanning && scan.services.isEmpty()) Caption("Taranıyor… (aynı ağda olmalı)")
            scan.services.forEach { Caption("• ${it.name}  [${it.type}]", color = DiLinkColors.TextPrimary) }
            scan.errors.forEach { Caption(it, color = DiLinkColors.Orange) }
        }

        GlassCard(Modifier.fillMaxWidth()) {
            SectionTitle("Yansıtma ayarları")
            Caption("Gösterge yansıtma kare hızı (Presentation preferredRefreshRate)")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30, 60).forEach { v ->
                    FilterChip(selected = fps == v, onClick = { settings.setProjectionFps(v) }, label = { Text("$v FPS") })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("HEVC (H.265) kayıt", color = DiLinkColors.TextPrimary)
                    Caption(if (hevcEncoderAvailable) "Donanım kodlayıcı mevcut" else "Bu cihazda HEVC kodlayıcı yok")
                }
                Switch(checked = hevc && hevcEncoderAvailable, enabled = hevcEncoderAvailable, onCheckedChange = settings::setPreferHevc)
            }
        }

        GlassCard(Modifier.fillMaxWidth()) {
            SectionTitle("Harici projeksiyon uygulamaları")
            if (apps.isEmpty()) Caption("DiPlay/DiAuto/CarLink benzeri uygulama bulunamadı.")
            apps.forEach { app ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(app.label, color = DiLinkColors.TextPrimary)
                        Caption(app.packageName)
                    }
                    Button(onClick = {
                        context.packageManager.getLaunchIntentForPackage(app.packageName)?.let { open(it) }
                    }) { Text("Başlat") }
                }
            }
        }
    }
}
