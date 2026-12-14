package com.bivaydi.premium.link

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.QrCode
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.CupertinoSwitch
import com.bivaydi.premium.core.ui.CupertinoTextField
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.StatusDot
import com.bivaydi.premium.core.ui.TopBadgeTokens
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.textStyle
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Ayarlar → "Telefon uygulaması": sunucu adresi, bağlantı anahtarı, telefon ekleme (6 haneli kod + QR),
 * eşleşmiş telefonlar ve iptal. Ana anahtar varsayılan KAPALI.
 */
@Composable
fun PhoneLinkSection(manager: PhoneLinkManager) {
    val p = LocalApplePalette.current
    val ui by manager.ui.collectAsStateWithLifecycle()
    val snap by manager.snapshot.collectAsStateWithLifecycle()
    var editing by remember(ui.origin) { mutableStateOf(ui.origin == null) }
    var draft by remember(ui.origin) { mutableStateOf(ui.origin.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }

    GroupedSection(
        header = "Telefon uygulaması",
        footer = "iPhone: Safari'de sunucu adresini açıp Paylaş → Ana Ekrana Ekle. Android: bivaydi-companion.apk ya da Chrome. " +
            "Telefondan: durum, konum, canlı kameralar, nöbetçi, iki yönlü ses (yalnız P'de) ve klima (yalnız \"Araç konfor kontrolleri\" " +
            "açıksa). Görüntü ve ses sunucudan geçmez; araçla telefon arasında uçtan uca şifreli akar. Telefon bağlıyken ekranda " +
            "\"Telefon bağlı\" rozeti görünür. Sürüş dinamiğine hiçbir komut yoktur.",
    ) {
        GroupedRow(
            "Telefon bağlantısı", icon = Icons.Rounded.PhoneIphone, iconTint = if (ui.enabled) p.green else p.gray,
            subtitle = when {
                !ui.enabled -> "Kapalı"
                snap.remoteActive -> PhoneLinkBadge.text(snap)
                else -> snap.phase.label + (snap.lastError?.takeIf { snap.phase == LinkPhase.BACKOFF || snap.phase == LinkPhase.AUTH_FAILED }?.let { " · $it" } ?: "")
            },
            trailing = { CupertinoSwitch(ui.enabled, manager::setEnabled, enabled = ui.origin != null || ui.enabled) },
        )
        if (editing) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CupertinoTextField(
                    value = draft, onValueChange = { draft = it.take(200); error = null },
                    placeholder = "Sunucu adresi (ör. 1-2-3-4.sslip.io)",
                    modifier = Modifier.weight(1f), maxLines = 1,
                    onSend = { error = manager.setServer(draft); if (error == null) editing = false },
                )
                PillButton(
                    "Kaydet", { error = manager.setServer(draft); if (error == null) editing = false },
                    primary = true, enabled = draft.isNotBlank(), modifier = Modifier.height(TouchTarget),
                )
                if (ui.origin != null) PillButton("Vazgeç", { editing = false; draft = ui.origin.orEmpty(); error = null }, modifier = Modifier.height(TouchTarget))
            }
            error?.let { Text(it, style = textStyle(14.sp, FontWeight.Medium, p.orange), modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 14.dp)) }
        } else {
            GroupedRow(
                "Sunucu adresi", icon = Icons.Rounded.Link, iconTint = p.blue,
                subtitle = ui.origin.orEmpty() + if (ui.registered) " · araç kayıtlı" else "",
                trailing = { PillButton("Değiştir", { editing = true }) },
            )
        }
        if (snap.phase == LinkPhase.AUTH_FAILED) {
            GroupedRow(
                "Sunucu bu aracı tanımıyor", iconTint = p.orange,
                subtitle = "Sunucu verisi sıfırlanmış olabilir. Yeniden kaydedin; telefonlar yeniden eşleşmeli.",
                trailing = { PillButton("Yeniden kaydol", manager::resetRegistration, tint = p.orange) },
            )
        }
        ui.message?.let { GroupedRow(it, divider = false) }
        val canPair = ui.enabled && snap.phase == LinkPhase.ONLINE
        GroupedRow(
            "Telefon ekle", icon = Icons.Rounded.QrCode, iconTint = p.indigo, divider = ui.pairing != null || ui.phones.isNotEmpty(),
            subtitle = if (canPair) "6 haneli kod ve QR, 5 dakika geçerli" else "Önce bağlantıyı açın (çevrimiçi olmalı)",
            trailing = {
                if (ui.pairing == null) PillButton("Kod al", manager::beginPairing, primary = true, enabled = canPair)
                else PillButton("İptal", manager::cancelPairing)
            },
        )
        ui.pairing?.let { PairingCard(it) }
        for ((i, ph) in ui.phones.withIndex()) key(ph.id) {
            var confirm by remember { mutableStateOf(false) }
            GroupedRow(
                ph.name,
                icon = Icons.Rounded.PhoneIphone,
                iconTint = when { ph.connected -> p.green; ph.online -> p.blue; else -> p.gray },
                subtitle = when {
                    ph.connected -> "Doğrudan bağlı"
                    ph.online -> "Çevrimiçi"
                    ph.lastSeenMs != null -> "Son görülme ${clock(ph.lastSeenMs)}"
                    else -> "Henüz bağlanmadı"
                },
                divider = i < ui.phones.lastIndex,
                trailing = {
                    if (!confirm) PillButton("Kaldır", { confirm = true }, tint = p.red)
                    else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("Eşleşmeyi iptal et", { confirm = false; manager.revoke(ph.id) }, tint = p.red, primary = true)
                        PillButton("Vazgeç", { confirm = false })
                    }
                },
            )
        }
    }
}

@Composable
private fun PairingCard(code: PhoneLinkManager.PairingCode) {
    val p = LocalApplePalette.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(code.code) { while (true) { now = System.currentTimeMillis(); delay(1_000) } }
    val qr = remember(code.qr) { code.qr?.let { qrBitmap(it, 480) } }
    val left = ((code.expiresAtMs - now) / 1000).coerceAtLeast(0)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        if (qr != null) {
            Box(Modifier.size(196.dp).clip(RoundedCornerShape(20.dp)).background(Color.White).padding(10.dp)) {
                Image(
                    qr.asImageBitmap(), contentDescription = "Eşleştirme QR kodu",
                    filterQuality = FilterQuality.None, modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Telefonda girin", style = textStyle(16.sp, FontWeight.Medium, p.secondaryLabel))
            Text(
                code.code.chunked(3).joinToString(" "),
                style = textStyle(56.sp, FontWeight.SemiBold, p.label),
                modifier = Modifier.semantics { contentDescription = "Eşleştirme kodu ${code.code.toList().joinToString(" ")}" },
            )
            Text(
                if (left > 0) "Geçerlilik: %d:%02d".format(left / 60, left % 60) else "Süresi doldu — yeni kod alın",
                style = textStyle(15.sp, FontWeight.Medium, if (left > 30) p.secondaryLabel else p.orange),
            )
            Text("QR'ı telefon kamerasıyla okutun ya da kodu bivaydi telefon uygulamasına yazın.", style = textStyle(14.sp, FontWeight.Normal, p.secondaryLabel))
        }
    }
}

/** Normal (dock'lu) yerleşimde üst ortadaki görünür rozet; Kokpit/tam ekranda LocksOffBadge aynı metni gösterir. */
@Composable
fun PhoneLinkBadgeOverlay() {
    val text by PhoneLinkIndicator.text.collectAsStateWithLifecycle()
    val t = text ?: return
    val p = LocalApplePalette.current
    Box(Modifier.fillMaxSize().padding(TopBadgeTokens.Inset), contentAlignment = Alignment.TopCenter) {
        Row(
            Modifier.height(TopBadgeTokens.Height).clip(RoundedCornerShape(50)).background(p.blue).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusDot(Color.White, 6.dp)
            Text(t, style = textStyle(TopBadgeTokens.Text, FontWeight.SemiBold, Color.White), maxLines = 1, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

private fun clock(ms: Long): String = SimpleDateFormat("d MMM HH:mm", Locale("tr")).format(Date(ms))

/** ZXing ile QR (yalnız kodlayıcı; ağ yok). */
internal fun qrBitmap(text: String, size: Int): Bitmap? = runCatching {
    val hints = mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.CHARACTER_SET to "UTF-8")
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
    val px = IntArray(m.width * m.height)
    for (y in 0 until m.height) for (x in 0 until m.width) px[y * m.width + x] = if (m.get(x, y)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
    Bitmap.createBitmap(px, m.width, m.height, Bitmap.Config.ARGB_8888)
}.getOrNull()
