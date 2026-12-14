package com.bivaydi.premium.feature.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.CupertinoSwitch
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.vehicle.VehicleTelemetryRepository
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

/** Bağlantı & tanılama (CarPlay sekmesinin alt sayfası): Apple Ayarlar tarzı gruplu listeler. */
@Composable
fun CarPlayBridgeScreen(
    diagnostics: ConnectivityDiagnostics,
    mdns: MdnsDiagnosticsScanner,
    settings: AppSettings,
    hevcEncoderAvailable: Boolean,
    onMirrorToCluster: () -> Unit,
    modifier: Modifier = Modifier,
    /** Verilirse "Araç verisi kaynakları" tanılaması gösterilir (OverDrive / BYDAuto / CarProperty / ADB / demo; salt okunur). */
    vehicle: VehicleTelemetryRepository? = null,
    /** Sol sütunun en üstüne eklenen bölüm (uygulama modülü: Uzaktan Tanılama Bağlantısı). */
    topSection: (@Composable () -> Unit)? = null,
) {
    val context = LocalContext.current
    val p = LocalApplePalette.current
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

    val left: @Composable (Modifier) -> Unit = { m ->
        Column(m, verticalArrangement = Arrangement.spacedBy(24.dp)) {
            topSection?.invoke()
            val r = report
            GroupedSection(header = "Ağ", footer = r?.notes?.joinToString("\n")?.ifBlank { null }) {
                GroupedRow("Aktif bağlantı", icon = Icons.Rounded.Router, iconTint = p.blue, value = r?.activeTransport ?: "…")
                GroupedRow(
                    "Wi-Fi", icon = Icons.Rounded.Wifi, iconTint = p.blue,
                    subtitle = r?.let {
                        listOfNotNull(
                            it.wifiSsid, it.wifiRssi?.let { v -> "$v dBm" }, it.wifiLinkMbps?.let { v -> "$v Mbps" },
                            it.wifiFrequencyMhz?.let { f -> if (f > 4900) "5 GHz" else "2.4 GHz" },
                        ).joinToString(" · ").ifBlank { null }
                    },
                    value = r?.let { if (it.wifiEnabled) "Açık" else "Kapalı" },
                    onClick = { open(Intent(Settings.ACTION_WIFI_SETTINGS)) },
                )
                GroupedRow(
                    "Kişisel erişim noktası", icon = Icons.Rounded.WifiTethering, iconTint = p.green,
                    value = if (r?.hotspotLikelyActive == true) "Açık" else "Görünmüyor",
                    onClick = {
                        val tether = Intent().setClassName("com.android.settings", "com.android.settings.TetherSettings")
                        if (open(tether).isFailure) open(Intent(Settings.ACTION_WIRELESS_SETTINGS))
                    },
                )
                GroupedRow(
                    "Bluetooth", icon = Icons.Rounded.Bluetooth, iconTint = p.blue,
                    value = when (r?.bluetoothEnabled) { true -> "Açık"; false -> "Kapalı"; null -> "—" },
                    onClick = { open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) },
                )
                GroupedRow(
                    "USB", icon = Icons.Rounded.Usb, iconTint = p.indigo, divider = false,
                    subtitle = r?.let { (it.usbDevices + it.usbAccessories).joinToString(", ").ifBlank { "Bağlı aygıt yok" } },
                    value = r?.batteryCurrentMa?.let { "$it mA" },
                )
            }
            GroupedSection(
                header = "AirPlay / RAOP / Cast keşfi",
                footer = "Aynı Wi-Fi ağındaki yayın hizmetlerini mDNS ile listeler (yalnızca teşhis).",
            ) {
                GroupedRow("Ağda tara", icon = Icons.Rounded.Cast, iconTint = p.purple, divider = scan.services.isNotEmpty() || scan.errors.isNotEmpty(),
                    trailing = { CupertinoSwitch(scanning, { scanning = it }) })
                scan.services.forEachIndexed { i, s ->
                    GroupedRow(s.name, subtitle = s.type, divider = i < scan.services.lastIndex || scan.errors.isNotEmpty())
                }
                scan.errors.forEachIndexed { i, e -> GroupedRow(e, divider = i < scan.errors.lastIndex) }
            }
            if (vehicle != null) VehicleDataSourcesSection(vehicle)
        }
    }

    val right: @Composable (Modifier) -> Unit = { m ->
        Column(m, verticalArrangement = Arrangement.spacedBy(24.dp)) {
            GroupedSection(
                header = "Projeksiyon uygulamaları",
                footer = "CarPlay görüntüsünü (Apple MFi doğrulaması gerektirir) DiPlay gibi bir alıcı sağlar; bu uygulama onunla birlikte çalışır.",
            ) {
                if (apps.isEmpty()) GroupedRow("DiPlay / DiAuto bulunamadı", icon = Icons.Rounded.Apps, iconTint = p.orange, divider = false)
                apps.forEachIndexed { i, app ->
                    GroupedRow(
                        app.label, subtitle = app.packageName, icon = Icons.Rounded.Apps, iconTint = p.green, divider = i < apps.lastIndex,
                        trailing = {
                            PillButton("Aç", { context.packageManager.getLaunchIntentForPackage(app.packageName)?.let { open(it) } }, primary = true)
                        },
                    )
                }
            }
            GroupedSection(header = "Yansıtma ve kayıt") {
                GroupedRow("Gösterge kare hızı", trailing = {
                    CupertinoSegmented(listOf("30 FPS", "60 FPS"), if (fps >= 60) 1 else 0, { settings.setProjectionFps(if (it == 1) 60 else 30) })
                })
                GroupedRow(
                    "HEVC (H.265) kayıt", icon = Icons.Rounded.Videocam, iconTint = p.red,
                    subtitle = if (hevcEncoderAvailable) "Donanım kodlayıcı mevcut" else "Bu cihazda HEVC kodlayıcı yok",
                    trailing = { CupertinoSwitch(hevc && hevcEncoderAvailable, settings::setPreferHevc, enabled = hevcEncoderAvailable) },
                )
                GroupedRow("Göstergeye yansıt", icon = Icons.Rounded.Cast, iconTint = p.blue, divider = false, onClick = onMirrorToCluster)
            }
            CarPlayNotificationsSection(settings)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton("Yenile", { refresh++ })
            }
        }
    }

    BoxWithConstraints(modifier) {
        if (maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                left(Modifier.weight(1f).verticalScroll(rememberScrollState()))
                right(Modifier.weight(1f).verticalScroll(rememberScrollState()))
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                left(Modifier.fillMaxWidth())
                right(Modifier.fillMaxWidth())
            }
        }
    }
}
