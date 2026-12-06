package com.bivaydi.premium.feature.media.adb

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.os.Process
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.adb.AdbCommandPolicy
import com.bivaydi.premium.core.vehicle.adb.AdbStatus
import com.bivaydi.premium.core.vehicle.adb.LocalAdb
import com.bivaydi.premium.feature.media.NowPlaying
import com.bivaydi.premium.feature.media.NowPlayingListenerService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Yerel ADB ile tek dokunuşta verilebilen özel erişimler (yalnız bu uygulamaya). */
enum class AdbGrantKind(val label: String) {
    NotificationListener("Bildirim erişimi"),
    UsageAccess("Kullanım erişimi"),
    /** "Diğer uygulamaların üzerinde göster" (SYSTEM_ALERT_WINDOW): ana ekran tuşu yönlendirmesi için arka plandan açılış. */
    Overlay("Diğer uygulamaların üzerinde gösterme"),
}

object AdbGrants {
    fun command(ctx: Context, kind: AdbGrantKind): String = when (kind) {
        AdbGrantKind.NotificationListener -> AdbCommandPolicy.allowListener(ctx.packageName, NowPlayingListenerService::class.java.name)
        AdbGrantKind.UsageAccess -> AdbCommandPolicy.allowUsageStats(ctx.packageName)
        AdbGrantKind.Overlay -> AdbCommandPolicy.allowOverlay(ctx.packageName)
    }

    fun isGranted(ctx: Context, kind: AdbGrantKind): Boolean = when (kind) {
        AdbGrantKind.NotificationListener -> NowPlaying.hasAccess(ctx)
        AdbGrantKind.UsageAccess -> runCatching {
            val ops = ctx.getSystemService(AppOpsManager::class.java) ?: return false
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName) == AppOpsManager.MODE_ALLOWED
        }.getOrDefault(false)
        AdbGrantKind.Overlay -> runCatching { Settings.canDrawOverlays(ctx) }.getOrDefault(false)
    }

    /** Yerel ADB ile verir (IO). Sonuçta erişim varsa true; hata metni ikinci değerde. */
    suspend fun grant(ctx: Context, kind: AdbGrantKind): Pair<Boolean, String?> = withContext(Dispatchers.IO) {
        val adb = LocalAdb.get(ctx)
        val r = adb.shell(command(ctx, kind))
        // Sistem değişikliği birkaç yüz ms içinde görünür.
        var ok = false
        repeat(6) { if (!ok) { ok = isGranted(ctx, kind); if (!ok) kotlinx.coroutines.delay(250) } }
        ok to (if (ok) null else r.exceptionOrNull()?.message ?: r.getOrNull()?.trim()?.take(160)?.ifEmpty { null } ?: "Erişim görünmüyor")
    }
}

/**
 * Her yere bırakılabilir düğme: ADB bağlıysa (ya da önceden onaylıysa) tek dokunuşla [kind] erişimini verir;
 * değilse "ADB bağlantısını kur" yönergesini ([AdbSetupDialog]) açar. Erişim zaten varsa hiçbir şey çizmez.
 */
@Composable
fun AdbGrantButton(kind: AdbGrantKind, modifier: Modifier = Modifier, onGranted: () -> Unit = {}) {
    val ctx = LocalContext.current
    val p = LocalApplePalette.current
    val adb = remember { LocalAdb.get(ctx) }
    val status by adb.status.collectAsState()
    val scope = rememberCoroutineScope()
    var granted by remember { mutableStateOf(AdbGrants.isGranted(ctx, kind)) }
    var running by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var setup by remember { mutableStateOf(false) }
    if (granted) return
    val ready = status is AdbStatus.Connected || adb.wasAuthorized
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        PillButton(
            when {
                running -> "Veriliyor…"
                ready -> "ADB ile ver"
                else -> "ADB bağlantısını kur"
            },
            {
                if (running) return@PillButton
                if (!ready) { setup = true; return@PillButton }
                running = true
                scope.launch {
                    val (ok, err) = AdbGrants.grant(ctx, kind)
                    running = false
                    granted = ok
                    error = err
                    if (ok) onGranted()
                }
            },
            primary = true, enabled = !running, modifier = Modifier.height(TouchTarget),
        )
        error?.let { Text(it, style = textStyle(14.sp, FontWeight.Medium, p.orange), maxLines = 2) }
    }
    if (setup) {
        AdbSetupDialog(onDismiss = { setup = false })
        // Bağlanınca pencere kapanır, düğme "ADB ile ver"e döner.
        LaunchedEffect(status) { if (status is AdbStatus.Connected) setup = false }
    }
}

/** "ADB bağlantısını kur" penceresi: adımlar + Bağlan + durum. */
@Composable
fun AdbSetupDialog(onDismiss: () -> Unit) {
    val p = LocalApplePalette.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints {
            Column(
                Modifier.widthIn(max = 760.dp).heightIn(max = maxHeight - 32.dp).clip(RoundedCornerShape(32.dp))
                    .background(if (p.dark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7))
                    .verticalScroll(rememberScrollState())
                    .padding(26.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text("ADB bağlantısını kur", style = textStyle(24.sp, FontWeight.SemiBold, p.label))
                AdbGuideAndControls()
                PillButton("Kapat", onDismiss, modifier = Modifier.height(TouchTarget))
            }
        }
    }
}

private val GUIDE_STEPS = listOf(
    "Ayarlar → Sistem → Cihaz hakkında → \"Derleme numarası\"na 7 kez dokunun (Geliştirici seçenekleri açılır).",
    "Geliştirici seçenekleri → \"USB hata ayıklama\" AÇIK, \"Ağ üzerinden ADB\" (ADB over network / port 5555) AÇIK.",
    "Aşağıdaki \"Bağlan\"a dokunun.",
    "Araç ekranında \"USB hata ayıklamaya izin verilsin mi?\" penceresi çıkar: \"Bu bilgisayara her zaman izin ver\" kutusunu " +
        "işaretleyip \"İzin ver\"e dokunun. Bir daha sorulmaz; uygulama her açılışta sessizce bağlanır.",
)

@Composable
private fun AdbGuideAndControls() {
    val ctx = LocalContext.current
    val p = LocalApplePalette.current
    val adb = remember { LocalAdb.get(ctx) }
    val status by adb.status.collectAsState()
    GUIDE_STEPS.forEachIndexed { i, s ->
        Text("${i + 1}. $s", style = textStyle(16.sp, FontWeight.Medium, p.secondaryLabel))
    }
    Text(
        "Not: Android 11+ \"Kablosuz hata ayıklama\" (eşleştirme kodlu) desteklenmez; \"Ağ üzerinden ADB\" gerekir.",
        style = textStyle(14.sp, FontWeight.Normal, p.tertiaryLabel),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        val busy = status is AdbStatus.Connecting || status is AdbStatus.AwaitingApproval
        PillButton(
            if (status is AdbStatus.Connected) "Bağlı" else if (busy) "Bekleniyor…" else "Bağlan",
            { adb.connect(interactive = true) },
            primary = true, enabled = !busy && status !is AdbStatus.Connected, modifier = Modifier.height(TouchTarget),
        )
        PillButton("Geliştirici seçenekleri", { openDeveloperOptions(ctx) }, modifier = Modifier.height(TouchTarget))
    }
    Text(status.label, style = textStyle(16.sp, FontWeight.SemiBold, statusColor(status)), maxLines = 2)
    (status as? AdbStatus.AwaitingApproval)?.let {
        Text(
            "Araç ekranındaki pencerede \"Her zaman izin ver\"i işaretleyip \"İzin ver\"e dokunun. Anahtar parmak izi: ${it.fingerprint}",
            style = textStyle(15.sp, FontWeight.Medium, p.orange),
        )
    }
}

@Composable
private fun statusColor(s: AdbStatus): Color {
    val p = LocalApplePalette.current
    return when (s) {
        is AdbStatus.Connected -> p.green
        is AdbStatus.AwaitingApproval, AdbStatus.Connecting, AdbStatus.NeedsApproval -> p.orange
        is AdbStatus.Disconnected -> p.secondaryLabel
    }
}

/**
 * Araç → Bağlantı ve tanılama sayfasındaki "ADB bağlantısı" bölümü: durum, Bağlan/Kes, yönerge, tek dokunuşla
 * erişimler, son komut sonuçları, "Anahtarı sıfırla".
 */
@Composable
fun AdbConnectionSection() {
    val ctx = LocalContext.current
    val p = LocalApplePalette.current
    val adb = remember { LocalAdb.get(ctx) }
    val status by adb.status.collectAsState()
    val log by adb.log.collectAsState()
    var confirmReset by remember { mutableStateOf(false) }
    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    GroupedSection(
        header = "ADB bağlantısı",
        footer = "Uygulama, aracın kendi ADB hizmetine (127.0.0.1) bağlanır ve yalnız beyaz listedeki komutları çalıştırır: " +
            "bildirim/kullanım erişimini kendine vermek, animasyon ölçekleri, uygulama kapatma (sistem/BYD/DiPlay/OverDrive hariç), " +
            "önbellek kırpma ve salt-okunur bellek bilgisi. Araca (CAN, sürüş sistemleri, setprop, yeniden başlatma, kaldırma) " +
            "hiçbir komut gönderilmez. RSA anahtarı yalnız bu cihazda saklanır.",
    ) {
        GroupedRow(
            "Yerel ADB", icon = Icons.Rounded.Usb,
            iconTint = if (status is AdbStatus.Connected) p.green else p.gray,
            subtitle = status.label,
            trailing = {
                when (status) {
                    is AdbStatus.Connected -> PillButton("Kes", { adb.disconnect() })
                    AdbStatus.Connecting, is AdbStatus.AwaitingApproval -> PillButton("Bekleniyor…", {}, enabled = false)
                    else -> PillButton("Bağlan", { adb.connect(interactive = true) }, primary = true)
                }
            },
        )
        Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (status !is AdbStatus.Connected) AdbGuideAndControls()
            AdbGrantKind.entries.forEach { k ->
                val ok = remember(status) { AdbGrants.isGranted(ctx, k) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        k.label + if (ok) " · verildi" else "",
                        style = textStyle(16.sp, FontWeight.Medium, if (ok) p.green else p.label),
                        modifier = Modifier.weight(1f),
                    )
                    if (!ok) AdbGrantButton(k)
                }
            }
        }
        if (log.isNotEmpty()) {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Son komutlar", style = textStyle(15.sp, FontWeight.SemiBold, p.secondaryLabel))
                log.forEach { e ->
                    Text(
                        "${fmt.format(Date(e.atMs))}  ${if (e.ok) "✓" else "✗"} ${e.command}\n   ${e.summary}",
                        style = textStyle(14.sp, FontWeight.Normal, if (e.ok) p.secondaryLabel else p.orange),
                        maxLines = 3,
                    )
                }
            }
        }
        GroupedRow(
            "Anahtarı sıfırla", icon = Icons.Rounded.Key, iconTint = p.red, divider = false,
            subtitle = if (confirmReset) "Emin misiniz? Yeni anahtar araç ekranında yeniden onay ister."
            else "Yeni RSA anahtarı üretir. Eski onayı araçta Geliştirici seçenekleri → \"USB hata ayıklama yetkilerini iptal et\" siler.",
            trailing = {
                if (confirmReset) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillButton("Vazgeç", { confirmReset = false })
                        PillButton("Sıfırla", { adb.resetKey(); confirmReset = false }, primary = true, tint = p.red)
                    }
                } else PillButton("Sıfırla", { confirmReset = true })
            },
        )
    }
}

/** Geliştirici seçeneklerini açmayı dener (DiLink gizleyebilir). */
fun openDeveloperOptions(ctx: Context): Boolean =
    runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
