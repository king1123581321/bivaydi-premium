package com.bivaydi.premium.floating

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.Space
import com.bivaydi.premium.core.vehicle.settings.AppSettings
import com.bivaydi.premium.feature.media.adb.AdbGrantButton
import com.bivaydi.premium.feature.media.adb.AdbGrantKind
import com.bivaydi.premium.memory.UsageAccess
import kotlinx.coroutines.delay

/**
 * Ayarlar → Ekran → "Uygulamaların üstünde göster: Kapalı / Balon / Mini dock / Bilgi hapı" (varsayılan Kapalı) +
 * izin durumu. İzin yoksa önce açıklama, sonra sistem sayfası; DiLink sayfayı açmazsa yerel ADB ile tek dokunuş
 * (`appops set <bu paket> SYSTEM_ALERT_WINDOW allow`; beyaz listede yalnız kendi paketimiz).
 */
@Composable
fun FloatingSettingsSection(settings: AppSettings) {
    val ctx = LocalContext.current
    val p = LocalApplePalette.current
    val modeIdx by settings.floatingMode.collectAsStateWithLifecycle()
    val permission by FloatingOverlay.permission.collectAsStateWithLifecycle()
    var usage by remember { mutableStateOf(UsageAccess.granted(ctx)) }
    val pageExists = remember { FloatingOverlay.permissionPageExists(ctx) }
    val mode = FloatingMode.fromIndex(modeIdx)

    // Sistem ayarından ya da ADB ile verilince durum yenilensin (servis de eşlenir).
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_500)
            val o = FloatingOverlay.granted(ctx)
            if (o != permission) FloatingOverlay.sync(ctx)
            usage = UsageAccess.granted(ctx)
        }
    }

    GroupedSection(
        header = "Uygulamaların üstünde",
        footer = "Spotify, Haritalar, YouTube ya da DiPlay öndeyken bivaydi'nin küçük paneli üstte kalır. " +
            "Balon sürüklenir ve kenara yapışır; dokununca mini dock açılır. Mini dock, Görünüm'deki dock kenarında durur. " +
            "bivaydi öndeyken ve ekran kapalıyken gizlenir; bölünmüş ekranda ve tam ekran videoda balona küçülür. " +
            "Açıkken küçük, sessiz bir bildirim görünür. Araca hiçbir komut gönderilmez.",
    ) {
        GroupedRow(
            "Uygulamaların üstünde göster",
            subtitle = when {
                mode == FloatingMode.Off -> "Kapalı (varsayılan)"
                !permission -> "${mode.title} · izin bekleniyor, görünmüyor"
                else -> "${mode.title} · başka bir uygulamaya geçince görünür"
            },
            icon = Icons.Rounded.Layers, iconTint = p.blue,
        )
        Box(Modifier.fillMaxWidth().padding(start = Space.S3, end = Space.S3, bottom = Space.S2)) {
            CupertinoSegmented(
                options = FloatingMode.entries.map { it.title },
                selected = mode.index,
                onSelect = { i ->
                    settings.setFloatingMode(FloatingMode.fromIndex(i).index)
                    FloatingOverlay.sync(ctx)
                },
            )
        }
        GroupedRow(
            "Diğer uygulamaların üzerinde gösterme",
            subtitle = when {
                permission -> "Verildi"
                pageExists -> "Verilmedi · Ayarlar'da bivaydi'yi bulup açın ya da ADB ile tek dokunuşla verin"
                else -> "Verilmedi · bu araçta izin sayfası yok; ADB ile tek dokunuşla verin"
            },
            icon = if (permission) Icons.Rounded.Layers else Icons.Rounded.Warning,
            iconTint = if (permission) p.green else p.orange,
            divider = true,
            trailing = {
                if (!permission) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S1)) {
                        AdbGrantButton(AdbGrantKind.Overlay, onGranted = { FloatingOverlay.sync(ctx) })
                        if (pageExists) PillButton("Ayarlar", { FloatingOverlay.openPermissionSettings(ctx) })
                    }
                }
            },
        )
        GroupedRow(
            "Kullanım erişimi (isteğe bağlı)",
            subtitle = if (usage) "Verildi · son uygulamalar ve bölünmüş ekran algılanır"
            else "Verilmedi · son uygulamalar bivaydi'den açılanlardır; bölünmüş ekran algılanmaz",
            icon = Icons.Rounded.History, iconTint = if (usage) p.green else p.gray,
            divider = false,
            trailing = {
                if (!usage) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S1)) {
                        AdbGrantButton(AdbGrantKind.UsageAccess, onGranted = { usage = true })
                        PillButton("Ayarlar", { UsageAccess.openSettings(ctx) })
                    }
                }
            },
        )
    }
}
