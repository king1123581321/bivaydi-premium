package com.bivaydi.premium.feature.launcher

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import com.bivaydi.premium.core.ui.CupertinoSwitch
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.StatusBadge
import com.bivaydi.premium.core.vehicle.VehicleTelemetryRepository
import com.bivaydi.premium.core.vehicle.adb.AdbCommandPolicy
import com.bivaydi.premium.core.vehicle.adb.LocalAdb
import com.bivaydi.premium.core.vehicle.data.BydAutoPermissions
import com.bivaydi.premium.core.vehicle.data.SourceLine
import com.bivaydi.premium.core.vehicle.data.SourceTone
import com.bivaydi.premium.core.vehicle.data.VehicleSourceStatus
import com.bivaydi.premium.core.vehicle.nav.CarPlayGuidanceHub
import com.bivaydi.premium.core.vehicle.settings.AppSettings
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Tanılama → "Araç verisi kaynakları": her kaynak (OverDrive / BYDAuto / CarProperty / ADB / Demo) için bir durum satırı.
 * Bir kaynağın bu araçta olmaması hata değildir (gri bilgi satırı); turuncu yalnız kullanıcının bir şey yapabildiği durumdur.
 * Sahibi bu bölümün fotoğrafını paylaşabilsin diye ayrıntı açıkça yazılır. Hiçbir kaynakta araca yazma yoktur.
 */
@Composable
fun VehicleDataSourcesSection(vehicle: VehicleTelemetryRepository) {
    val p = LocalApplePalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val active by vehicle.activeSource.collectAsState()
    val byd by vehicle.bydAuto.probe.collectAsState()
    val car by vehicle.carProperty.probe.collectAsState()
    var grantMsg by remember { mutableStateOf<String?>(null) }
    var granting by remember { mutableStateOf(false) }

    fun tint(t: SourceTone) = when (t) {
        SourceTone.OK -> p.green
        SourceTone.WARN -> p.orange
        SourceTone.INFO -> p.gray
    }

    GroupedSection(
        header = "Araç verisi kaynakları",
        footer = VehicleSourceStatus.PRIORITY + ". Tüm kaynaklar yalnız okunur; araca hiçbir değer yazılmaz. " +
            "Bu araçta olmayan kaynak gri görünür ve normaldir." +
            (if (byd.probedAtMs > 0) " · BYDAuto son tarama " + clock(byd.probedAtMs) else ""),
    ) {
        val act = VehicleSourceStatus.active(active)
        SourceRow(act, tint(act.tone), Icons.Rounded.DirectionsCar)
        val od = VehicleSourceStatus.overDrive(active)
        SourceRow(od, tint(od.tone))
        val bl = VehicleSourceStatus.bydAuto(byd, active)
        SourceRow(bl, tint(bl.tone)) {
            PillButton("Yeniden dene", { vehicle.restartBydAuto(resetProbe = true) })
        }
        val cl = VehicleSourceStatus.carProperty(car)
        SourceRow(cl, tint(cl.tone), Icons.Rounded.Info) {
            PillButton("Yeniden dene", { scope.launch { runCatching { vehicle.carProperty.probeNow() } } })
        }
        val al = VehicleSourceStatus.adb(active)
        SourceRow(al, tint(al.tone))
        val dl = VehicleSourceStatus.demo(active)
        SourceRow(dl, tint(dl.tone), divider = false)
    }

    // ---- BYDAuto ayrıntısı (yalnız sınıflar bulunduysa; yoksa yukarıdaki gri satır yeterli)
    if (byd.classesFound) {
        val missing = byd.missingGrants
        GroupedSection(
            header = "BYDAuto ayrıntısı · ${byd.classSource ?: "—"}",
            footer = "Okunan değerler ham değerlerdir (ölçek ve kodlama bu araçta doğrulanmadı). \"İzin ver\" yalnız bu uygulamaya, " +
                "yalnız BYDAUTO okuma izinlerini (ve klima SET) yerel ADB ile \"pm grant\" eder; önce yukarıdaki ADB bağlantısını kurun.",
        ) {
            if (missing.isNotEmpty()) {
                GroupedRow(
                    "Eksik izin: ${missing.size}", subtitle = (grantMsg ?: missing.joinToString { it.removePrefix(BydAutoPermissions.PREFIX) }),
                    icon = Icons.Rounded.VpnKey, iconTint = p.orange,
                    trailing = {
                        PillButton("İzin ver (ADB)", {
                            granting = true
                            scope.launch {
                                val adb = LocalAdb.get(context)
                                val pkg = context.packageName
                                var ok = 0
                                val errors = mutableListOf<String>()
                                for (perm in missing) {
                                    val cmd = AdbCommandPolicy.grantBydAuto(pkg, perm) ?: continue
                                    val res = adb.shell(cmd)
                                    val out = res.getOrNull()
                                    when {
                                        out == null -> errors.add(res.exceptionOrNull()?.message ?: "ADB hatası")
                                        out.isBlank() -> ok += 1
                                        else -> errors.add("${perm.removePrefix(BydAutoPermissions.PREFIX)}: ${out.trim().take(80)}")
                                    }
                                }
                                grantMsg = "Verildi: $ok/${missing.size}" + (if (errors.isEmpty()) "" else " · " + errors.distinct().take(3).joinToString(" · "))
                                granting = false
                                vehicle.restartBydAuto(resetProbe = true)
                            }
                        }, primary = true, enabled = !granting)
                    },
                )
            }
            val shown = byd.devices.filter { it.classFound }
            shown.forEachIndexed { i, d ->
                val permText = d.permissions.joinToString(" · ") { s ->
                    val k = s.name.substringAfterLast('_')
                    when {
                        !s.defined -> "$k tanımsız"
                        s.granted == true -> "$k ✓"
                        else -> "$k ✗ (${s.protection})"
                    }
                }
                val sampleText = d.samples.joinToString(" · ") { "${it.first}: ${it.second}" }.ifBlank { null }
                GroupedRow(
                    d.device.label,
                    subtitle = listOfNotNull(
                        d.device.simpleName,
                        permText,
                        sampleText,
                        d.error?.let { "Hata: $it" },
                        d.unverifiedSetters.takeIf { it.isNotEmpty() }?.let { "Bulundu ama doğrulanmadı (çağrılmaz): ${it.joinToString()}" },
                    ).joinToString("\n"),
                    divider = i < shown.lastIndex,
                    trailing = {
                        when {
                            d.readable -> StatusBadge("Okunuyor", p.green)
                            d.instanceOk -> StatusBadge("Değer yok", p.gray)
                            d.permissions.any { it.needsAdbGrant } -> StatusBadge("İzin gerekli", p.orange)
                            else -> StatusBadge("Okunamıyor", p.gray)
                        }
                    },
                )
            }
        }
    }

    // ---- CarProperty ayrıntısı yalnız kütüphane varsa (AAOS değilse gri satır yeterli)
    if (car.libraryPresent && car.props.isNotEmpty()) {
        GroupedSection(header = "CarPropertyManager ayrıntısı") {
            car.props.forEachIndexed { i, r ->
                val perm = when (r.permissionGranted) {
                    true -> "izin verildi"
                    false -> "izin YOK"
                    null -> "izin tanımsız"
                }
                GroupedRow(
                    r.name,
                    subtitle = listOfNotNull("${r.permission.substringAfterLast('.')} · $perm", r.detail).joinToString(" · "),
                    value = r.status.label,
                    divider = i < car.props.lastIndex,
                )
            }
        }
    }
}

/** Kaynak satırı: durum rozeti + isteğe bağlı düğme. Gri = normal/bilgi, turuncu = kullanıcı bir şey yapabilir. */
@Composable
private fun SourceRow(
    l: SourceLine,
    color: Color,
    icon: ImageVector? = null,
    divider: Boolean = true,
    extra: (@Composable () -> Unit)? = null,
) {
    GroupedRow(
        l.title, subtitle = l.detail, icon = icon, iconTint = if (icon != null) color else null, divider = divider,
        trailing = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusBadge(l.status, color)
                extra?.invoke()
            }
        },
    )
}

/**
 * "Son navigasyon bildirimleri": DiPlay / AutoKit / Carlinkit / Google Haritalar bildirimlerinin son 10'u
 * (paket, başlık, metin, zaman, ayrıştırma sonucu). DiPlay'in gerçek biçimini araç fotoğrafından öğrenmek için.
 * Yalnız bellekte tutulur; diske yazılmaz. Dışarı yalnız sahibi "Uzaktan Tanılama Bağlantısı"nı açtıysa
 * (status.json içinde, son 10 kayıt) gönderilir.
 */
@Composable
fun CarPlayNotificationsSection(settings: AppSettings) {
    val p = LocalApplePalette.current
    val context = LocalContext.current
    val recent by CarPlayGuidanceHub.recent.collectAsState()
    val guidance by CarPlayGuidanceHub.guidance.collectAsState()
    val voice by settings.carPlayVoice.collectAsState()
    var refresh by remember { mutableIntStateOf(0) }
    val access = remember(refresh) {
        runCatching { NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName) }.getOrDefault(false)
    }
    GroupedSection(
        header = "Son navigasyon bildirimleri",
        footer = "CarPlay talimatı, DiPlay ve bilinen yansıtma uygulamalarının bildirimlerinden okunur (ikincil kaynak; " +
            "kendi rotanız yokken gösterge, HUD ve Kokpit kullanır, \"CarPlay\" diye işaretlenir). Bilinmeyen alan uydurulmaz. " +
            "Liste yalnız bellekte tutulur; Uzaktan Tanılama Bağlantısı açıksa son 10 kayıt geliştiriciye gider.",
    ) {
        GroupedRow(
            "Bildirim erişimi", icon = Icons.Rounded.Notifications, iconTint = if (access) p.green else p.orange,
            value = if (access) "Açık" else "Kapalı",
            onClick = {
                runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                refresh++
            },
        )
        GroupedRow(
            "Şu anki CarPlay talimatı", icon = Icons.Rounded.Navigation, iconTint = p.blue,
            subtitle = guidance?.let { CarPlayGuidanceHub.describe(it).ifBlank { null } ?: it.instruction } ?: "Yok",
        )
        GroupedRow(
            "CarPlay talimatını sesli oku", subtitle = "Kendi rotanız yokken · CarPlay de okuyorsa çift ses olur",
            divider = recent.isNotEmpty(),
            trailing = { CupertinoSwitch(voice, settings::setCarPlayVoice) },
        )
        recent.forEachIndexed { i, e ->
            GroupedRow(
                "${clock(e.wallMs)} · ${e.packageName}",
                subtitle = listOfNotNull(
                    "Başlık: ${e.title.ifBlank { "—" }}",
                    "Metin: ${e.text.ifBlank { "—" }}",
                    e.subText.takeIf { it.isNotBlank() }?.let { "Alt: $it" },
                    e.bigText.takeIf { it.isNotBlank() && it != e.text }?.let { "Uzun: $it" },
                    "Ayrıştırma: ${e.parsed ?: "anlaşılamadı"}",
                ).joinToString("\n"),
                divider = i < recent.lastIndex,
            )
        }
    }
}

private fun clock(ms: Long): String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ms))
