package com.bivaydi.premium.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.CupertinoSwitch
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.vehicle.settings.AppSettings
import com.bivaydi.premium.feature.media.adb.AdbGrantButton
import com.bivaydi.premium.feature.media.adb.AdbGrantKind
import com.bivaydi.premium.memory.UsageAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Ayarlar → Modlar ve akıllı özellikler → "Ana ekran tuşu" bölümü. */
@Composable
fun HomeButtonSettingsSection(settings: AppSettings) {
    val ctx = LocalContext.current
    val p = LocalApplePalette.current
    val on by settings.homeButtonRedirect.collectAsStateWithLifecycle()
    var usage by remember { mutableStateOf(HomeRedirect.usageGranted(ctx)) }
    var overlay by remember { mutableStateOf(HomeRedirect.overlayGranted(ctx)) }
    var launchers by remember { mutableStateOf(HomeRedirect.systemLaunchers(ctx)) }
    var finding by remember { mutableStateOf(false) }
    var findError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    // Sistem ayarlarından dönünce ya da ADB ile verilince durum yenilensin; değişince servis eşlenir.
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_500)
            val u = HomeRedirect.usageGranted(ctx)
            val o = HomeRedirect.overlayGranted(ctx)
            // Servis ana ekranı ADB ile bulup önbelleğe yazmış olabilir.
            if (launchers.isEmpty()) HomeRedirect.systemLaunchers(ctx).takeIf { it.isNotEmpty() }?.let { launchers = it }
            if (u != usage || o != overlay) {
                usage = u
                overlay = o
                HomeRedirect.sync(ctx)
            }
        }
    }

    val ready = usage && overlay && launchers.isNotEmpty()
    GroupedSection(
        header = "Ana ekran tuşu",
        footer = "Araçtaki ev tuşuna basınca bivaydi açılır. BYD ana ekranına gitmek için ev tuşuna 3 sn içinde iki kez basın. " +
            "bivaydi sistemin ana ekranı olmaz; BYD ana ekranının öne geldiği kullanım olaylarından algılanır. " +
            "Kullanım erişimi ve \"Diğer uygulamaların üzerinde gösterme\" izni gerekir; açıkken küçük, sessiz bir bildirim görünür. " +
            "Araca hiçbir komut gönderilmez.",
    ) {
        GroupedRow(
            "Ana ekran tuşu bivaydi'yi açsın",
            subtitle = when {
                !on -> "Kapalı (varsayılan)"
                launchers.isEmpty() -> "Sistem ana ekranı henüz bulunamadı"
                !ready -> "Açık · izinler eksik, çalışmıyor"
                else -> "Açık · çalışıyor"
            },
            icon = Icons.Rounded.Home, iconTint = p.blue,
            trailing = {
                CupertinoSwitch(on, { v ->
                    settings.setHomeButtonRedirect(v)
                    HomeRedirect.sync(ctx)
                })
            },
        )
        PermissionRow(
            title = "Kullanım erişimi",
            granted = usage,
            kind = AdbGrantKind.UsageAccess,
            onGranted = { usage = true; HomeRedirect.sync(ctx) },
            openSettings = { UsageAccess.openSettings(ctx) },
        )
        PermissionRow(
            title = "Diğer uygulamaların üzerinde gösterme",
            granted = overlay,
            kind = AdbGrantKind.Overlay,
            onGranted = { overlay = true; HomeRedirect.sync(ctx) },
            openSettings = { HomeRedirect.openOverlaySettings(ctx) },
        )
        GroupedRow(
            "Algılanan ana ekran",
            subtitle = if (launchers.isEmpty()) findError ?: "Bu sürüm paketi gizliyor olabilir; yerel ADB ile salt okunur sorgu yapılır" else null,
            value = launchers.joinToString(", ").ifEmpty { "Bulunamadı" },
            divider = false,
            trailing = {
                if (launchers.isEmpty()) {
                    PillButton(if (finding) "Aranıyor…" else "ADB ile bul", {
                        if (finding) return@PillButton
                        finding = true
                        findError = null
                        scope.launch {
                            val pkg = withContext(Dispatchers.IO) { runCatching { HomeRedirect.detectViaShell(ctx) }.getOrNull() }
                            finding = false
                            if (pkg != null) {
                                launchers = setOf(pkg)
                                HomeRedirect.requestRescan()
                                HomeRedirect.sync(ctx)
                            } else {
                                findError = "Bulunamadı · önce yerel ADB bağlantısını kurun (Kullanım erişimi → ADB bağlantısını kur)"
                            }
                        }
                    }, enabled = !finding)
                }
            },
        )
    }
}

@Composable
private fun PermissionRow(
    title: String,
    granted: Boolean,
    kind: AdbGrantKind,
    onGranted: () -> Unit,
    openSettings: () -> Unit,
) {
    GroupedRow(
        title,
        subtitle = if (granted) "✓ Verildi" else "✗ Verilmedi",
        trailing = {
            if (!granted) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Yerel ADB ile tek dokunuş (beyaz listede: appops set <bu paket> GET_USAGE_STATS|SYSTEM_ALERT_WINDOW allow).
                    AdbGrantButton(kind, onGranted = onGranted)
                    PillButton("Ayarlar", openSettings)
                }
            }
        },
    )
}
