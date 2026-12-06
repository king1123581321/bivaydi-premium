package com.bivaydi.premium.carlink

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.CupertinoSwitch
import com.bivaydi.premium.core.ui.CupertinoTextField
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.StatusDot
import com.bivaydi.premium.core.ui.textStyle
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
private fun rememberNow(periodMs: Long = 15_000L): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(periodMs) { while (true) { now = System.currentTimeMillis(); delay(periodMs) } }
    return now
}

/** Araç → Bağlantı ve tanılama sayfasındaki bölüm. */
@Composable
fun CarLinkSection(manager: CarLinkManager, valet: Boolean) {
    val p = LocalApplePalette.current
    val s by manager.state.collectAsStateWithLifecycle()
    if (!s.available) {
        LinkCodeSection(manager, s, configured = false)
        return
    }
    val now = rememberNow()
    GroupedSection(
        header = "Uzaktan Tanılama Bağlantısı",
        footer = "Varsayılan kapalı. Açıkken geliştirici, sahibinin özel aktarım alanı (${manager.targetLabel}) üzerinden bu uygulamanın " +
            "durumunu (30 sn'de bir; konum koordinatı, Wi-Fi adı, Bluetooth adresi YOK), istek üzerine bu uygulamanın ekran " +
            "görüntüsünü, ön kamera karesini ve yalnız bu uygulamanın günlüğünü görür; görünümü değiştirebilir. Araca hiçbir " +
            "komut gönderilmez, uygulama kurulmaz. 3 saat sonra ya da Vale modunda kendiliğinden kapanır; kapanınca bekleyen " +
            "dosyalar silinir. Araç hareket hâlindeyken uzaktan ekran/görünüm değişikliği yapılmaz.",
    ) {
        GroupedRow(
            "Uzaktan bağlantı", icon = Icons.Rounded.CloudUpload, iconTint = if (s.enabled) p.green else p.gray,
            subtitle = when {
                valet -> "Vale modunda kullanılamaz"
                s.enabled -> "Açık · ${carLinkRemainingText(CarLinkSessionPolicy.remainingMs(s.enabledAtMs, now))} sonra kapanır"
                else -> s.lastStopReason ?: "Kapalı"
            },
            trailing = { CupertinoSwitch(s.enabled, manager::setEnabled, enabled = !valet || s.enabled) },
        )
        GroupedRow("Cihaz kimliği", subtitle = "${manager.targetLabel} · car/${manager.deviceId}/", value = manager.deviceId)
        if (s.enabled) {
            GroupedRow(
                "Son yükleme",
                value = if (s.lastUploadMs > 0) clock(s.lastUploadMs) else "Henüz yok",
                subtitle = "Toplam ${s.uploads} · kuyrukta ${s.queueCount} dosya (${"%.1f".format(s.queueBytes / 1048576.0)} MB)",
            )
            GroupedRow("Son komut yoklaması", value = if (s.lastPollMs > 0) clock(s.lastPollMs) else "Henüz yok")
        }
        s.lastError?.let { GroupedRow("Son hata", subtitle = it) }
        GroupedRow(
            "Uzaktan görünüm değişikliği", icon = Icons.Rounded.Restore, iconTint = p.orange, divider = false,
            subtitle = if (s.uiOverrideActive) "Etkin: tema/düzen uzaktan değiştirildi" else "Yok",
            trailing = { PillButton("Varsayılana dön", manager::resetUiOverride, enabled = s.uiOverrideActive) },
        )
    }
    if (!manager.builtIn) LinkCodeSection(manager, s, configured = true)
}

/**
 * "Bağlantı ayarı": tek metin kutusu, `URL|ANAHTAR` biçiminde bağlantı kodu (yapıştırılır). Kod ekranda gizli
 * (parola gibi) yazılır, kaydedildikten sonra yalnız anahtarın son 4 karakteri görünür; günlüğe yazılmaz.
 * Derlemede yerleşik bağlantı varsa bu bölüm gösterilmez (yerleşik olan öncelikli).
 */
@Composable
private fun LinkCodeSection(manager: CarLinkManager, s: CarLinkManager.UiState, configured: Boolean) {
    val p = LocalApplePalette.current
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(!configured) }
    GroupedSection(
        header = if (configured) "Bağlantı ayarı" else "Uzaktan Tanılama Bağlantısı",
        footer = "Bağlantı kodu, geliştiricinin verdiği \"adres|anahtar\" satırıdır (Apps Script web uygulaması). " +
            "Bu cihazda saklanır; ekranda yalnız anahtarın son 4 karakteri görünür.",
    ) {
        if (configured && !editing) {
            GroupedRow(
                "Bağlantı kodu", icon = Icons.Rounded.Key, iconTint = p.green, divider = false,
                subtitle = "Kayıtlı · ${manager.targetLabel} · anahtar ${s.codeMasked ?: "…"}",
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("Değiştir", { editing = true; error = null })
                        PillButton("Sil", { manager.clearLinkCode(); code = ""; editing = true }, tint = p.red)
                    }
                },
            )
        } else {
            if (!configured) {
                GroupedRow(
                    "Uzaktan bağlantı ayarlanmadı", icon = Icons.Rounded.CloudUpload, iconTint = p.gray,
                    subtitle = "Açmak için bağlantı kodunu yapıştırın.",
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CupertinoTextField(
                    value = code, onValueChange = { code = it.take(700); error = null },
                    placeholder = "https://script.google.com/macros/s/…/exec|anahtar",
                    modifier = Modifier.weight(1f), maxLines = 1, secret = true,
                    onSend = { error = manager.saveLinkCode(code); if (error == null) { code = ""; editing = false } },
                )
                PillButton(
                    "Kaydet", { error = manager.saveLinkCode(code); if (error == null) { code = ""; editing = false } },
                    primary = true, enabled = code.isNotBlank(), modifier = Modifier.height(TouchTarget),
                )
                if (configured) PillButton("Vazgeç", { editing = false; code = ""; error = null }, modifier = Modifier.height(TouchTarget))
            }
            error?.let {
                Text(it, style = textStyle(14.sp, FontWeight.Medium, p.orange), modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 14.dp))
            }
        }
    }
}

/**
 * Bağlantı açıkken HER ekranda görünen kalıcı çip ("Uzaktan bağlantı açık"); her yüklemede kısa süre parlar.
 * Popup: yerleşimi itmez; ekran görüntüsüne (PixelCopy ana pencere) girmez.
 */
@Composable
fun CarLinkChip(manager: CarLinkManager, unread: Int = 0, onChat: (() -> Unit)? = null, onClick: () -> Unit) {
    val s by manager.state.collectAsStateWithLifecycle()
    if (!s.enabled) return
    val p = LocalApplePalette.current
    val now = rememberNow(30_000L)
    val glow = remember { Animatable(0f) }
    LaunchedEffect(s.pulse) {
        if (s.pulse == 0) return@LaunchedEffect
        glow.snapTo(1f)
        glow.animateTo(0f, tween(1_200))
    }
    Popup(alignment = Alignment.TopEnd) {
        Row(Modifier.padding(top = 12.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        // Okunmamış geliştirici yanıtı varsa çipin solunda sohbet düğmesi (rozetli).
        if (unread > 0 && onChat != null) DevChatBubbleButton(unread, onChat)
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(Color(0xFF1C1C1E).copy(alpha = 0.92f))
                .background(p.green.copy(alpha = 0.10f + 0.45f * glow.value))
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StatusDot(p.green, 10.dp)
            Icon(Icons.Rounded.CloudUpload, null, tint = Color.White)
            Text(
                "Uzaktan bağlantı açık · ${carLinkRemainingText(CarLinkSessionPolicy.remainingMs(s.enabledAtMs, now))}",
                style = textStyle(15.sp, FontWeight.SemiBold, Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        }
    }
}

private fun clock(ms: Long): String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ms))
