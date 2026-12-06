package com.bivaydi.premium.feature.launcher

import android.content.Intent
import android.provider.Settings
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import com.bivaydi.premium.core.ui.CupertinoSwitch
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.vehicle.data.CarPropertySource
import com.bivaydi.premium.core.vehicle.nav.CarPlayGuidanceHub
import com.bivaydi.premium.core.vehicle.settings.AppSettings
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Tanılama: Android Automotive CarPropertyManager okunabiliyor mu (özellik başına sonuç + SecurityException).
 * Sahibi bu bölümün fotoğrafını çekip paylaşabilsin diye tüm ayrıntı açıkça yazılır. Yalnız okuma denenir.
 */
@Composable
fun CarPropertyDiagnosticsSection(carProperty: CarPropertySource) {
    val p = LocalApplePalette.current
    val probe by carProperty.probe.collectAsState()
    val scope = rememberCoroutineScope()
    val header = when {
        !probe.tried -> "Henüz denenmedi"
        !probe.libraryPresent -> "android.car yok"
        !probe.connected -> "Bağlanamadı"
        probe.anyReadable -> "Bağlı · okunuyor"
        else -> "Bağlı · okunamıyor"
    }
    GroupedSection(
        header = "Araç verisi · CarPropertyManager",
        footer = "Yalnız okuma (hız, vites, sinyal, direksiyon açısı); araca hiçbir değer yazılmaz. " +
            "DiLink Android Automotive değilse burada \"android.car yok\" görünmesi normaldir. " +
            "Öncelik: OverDrive > CarProperty > ADB > demo. " +
            (probe.error ?: "") +
            (if (probe.probedAtMs > 0) " · Son deneme " + clock(probe.probedAtMs) else ""),
    ) {
        GroupedRow(
            "Durum", icon = Icons.Rounded.DirectionsCar, iconTint = if (probe.anyReadable) p.green else p.orange,
            subtitle = "Kütüphane: ${yesNo(probe.libraryPresent)} · Otomotiv özelliği: ${yesNo(probe.automotiveFeature)} · " +
                "Bağlı: ${yesNo(probe.connected)}",
            value = header,
            trailing = {
                PillButton("Yeniden dene", { scope.launch { runCatching { carProperty.probeNow() } } })
            },
        )
        probe.props.forEachIndexed { i, r ->
            val perm = when (r.permissionGranted) {
                true -> "izin verildi"
                false -> "izin YOK"
                null -> "izin tanımsız"
            }
            GroupedRow(
                r.name,
                subtitle = listOfNotNull("${r.permission.substringAfterLast('.')} · $perm", r.detail).joinToString(" · "),
                value = r.status.label,
                divider = i < probe.props.lastIndex,
            )
        }
        if (probe.props.isEmpty()) GroupedRow("Özellik sonucu yok", divider = false)
    }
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

private fun yesNo(b: Boolean) = if (b) "var" else "yok"

private fun clock(ms: Long): String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ms))
