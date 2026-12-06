package com.bivaydi.premium.feature.media

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.textStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Ayrıcalıklı kabuk (uygulamanın `memory` modülündeki PrivilegedShell); BivaydiApp bağlar.
 * Yalnız kabuk UID 2000 (adb) ya da 0 (root) ise [isPrivileged] true döner. İkisi de IO iş parçacığında çağrılır.
 */
interface PrivilegedRunner {
    fun isPrivileged(): Boolean
    fun run(command: String): String?
}

/**
 * Bildirim erişimi yardımcısı. DiLink bazı sürümlerde "Bildirim erişimi" ayar sayfasını gizler / açmaz:
 *  1) önce `ACTION_NOTIFICATION_LISTENER_SETTINGS`, olmazsa (API 30+) doğrudan bu uygulamanın ayrıntı sayfası;
 *  2) hiçbiri açılamazsa ya da kullanıcı döndüğünde erişim hâlâ yoksa "ADB ile tek seferlik izin" sayfası
 *     ([NotificationAccessSheetHost]) kopyalanabilir komutla gösterilir; ayrıcalıklı kabuk varsa tek dokunuşla verilir.
 * Erişim isteğe bağlıdır: Spotify yayını + medya tuşları erişimsiz de çalışır.
 */
object NotificationAccess {
    /** Manifestteki dinleyici (R8 adını değiştirmez: manifest bileşeni). */
    const val LISTENER_CLASS = "com.bivaydi.premium.feature.media.NowPlayingListenerService"

    @Volatile var privileged: PrivilegedRunner? = null

    private val _sheet = MutableStateFlow(false)
    val sheet: StateFlow<Boolean> = _sheet.asStateFlow()

    /** Ayar ekranı açıldı, dönüş bekleniyor (dönüşte erişim yoksa sayfa açılır). */
    @Volatile internal var awaitingReturn = false
    /** İstekten sonra etkinlik en az bir kez duraklatıldı mı (ayar ekranı gerçekten öne geldi mi). */
    @Volatile internal var pausedSinceRequest = false
    private val _requests = MutableStateFlow(0L)
    internal val requests: StateFlow<Long> = _requests.asStateFlow()

    fun shellCommand(pkg: String, cls: String = LISTENER_CLASS): String = "cmd notification allow_listener $pkg/$cls"
    fun adbCommand(pkg: String, cls: String = LISTENER_CLASS): String = "adb shell " + shellCommand(pkg, cls)

    private fun listenerClass(): String = NowPlayingListenerService::class.java.name
    fun adbCommand(ctx: Context): String = adbCommand(ctx.packageName, listenerClass())

    /** "Erişim ver": ayar sayfasını dener; açılamazsa hemen ADB sayfasını gösterir. */
    fun request(ctx: Context) {
        if (NowPlaying.hasAccess(ctx)) return
        if (openSettings(ctx, preferDetail = false)) {
            markAwaiting()
        } else {
            awaitingReturn = false
            _sheet.value = true
        }
    }

    internal fun markAwaiting() {
        awaitingReturn = true
        pausedSinceRequest = false
        _requests.value = _requests.value + 1
    }

    fun showSheet() { _sheet.value = true }
    fun dismissSheet() { _sheet.value = false }

    /** Ayar sayfalarını sırayla dener; biri açıldıysa true. */
    fun openSettings(ctx: Context, preferDetail: Boolean): Boolean {
        val list = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        val detail = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                ComponentName(ctx.packageName, listenerClass()).flattenToString(),
            )
        } else null
        val order = if (preferDetail) listOfNotNull(detail, list) else listOfNotNull(list, detail)
        for (i in order) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            // Hiç çözülmüyorsa (BYD kaldırmış) atla; manifest <queries> bu iki eylemi görünür kılar.
            val resolved = runCatching { ctx.packageManager.resolveActivity(i, 0) }.getOrNull()
            if (resolved == null) continue
            // ActivityNotFound / SecurityException → sıradaki. Açılıp hiçbir şey yapmayan sayfayı
            // [NotificationAccessSheetHost] dönüşte (ya da 2 sn içinde öne gelmezse) yakalar.
            if (runCatching { ctx.startActivity(i) }.isSuccess) return true
        }
        return false
    }

    /** Ayrıcalıklı kabukla izni verir (IO'da çağrılmalı). Sonuçta erişim varsa true. */
    fun grantWithShell(ctx: Context): Boolean {
        val r = privileged ?: return false
        if (!runCatching { r.isPrivileged() }.getOrDefault(false)) return false
        runCatching { r.run(shellCommand(ctx.packageName, listenerClass())) }
        return NowPlaying.hasAccess(ctx)
    }

    internal fun onResumed(ctx: Context) {
        if (!awaitingReturn) return
        awaitingReturn = false
        if (!NowPlaying.hasAccess(ctx)) _sheet.value = true
    }
}

/**
 * Kök ekrana bir kez yerleştirilir: ayar ekranından dönüşü izler, gerekirse "ADB ile tek seferlik izin" sayfasını açar.
 */
@Composable
fun NotificationAccessSheetHost() {
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_PAUSE -> NotificationAccess.pausedSinceRequest = true
                Lifecycle.Event.ON_RESUME -> if (NotificationAccess.pausedSinceRequest) NotificationAccess.onResumed(ctx)
                else -> Unit
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    // Ayar ekranı "açıldı" görünüp öne hiç gelmediyse (DiLink sessizce yutuyor) 2 sn sonra sayfayı göster.
    val req by NotificationAccess.requests.collectAsState()
    LaunchedEffect(req) {
        if (req == 0L) return@LaunchedEffect
        delay(2_000)
        if (NotificationAccess.awaitingReturn && !NotificationAccess.pausedSinceRequest) {
            NotificationAccess.awaitingReturn = false
            if (!NowPlaying.hasAccess(ctx)) NotificationAccess.showSheet()
        }
    }
    val visible by NotificationAccess.sheet.collectAsState()
    if (visible) AdbAccessSheet(onDismiss = { NotificationAccess.dismissSheet() })
}

@Composable
private fun AdbAccessSheet(onDismiss: () -> Unit) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val command = remember { NotificationAccess.adbCommand(ctx) }
    var copied by remember { mutableStateOf(false) }
    var privilegedOk by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var granted by remember { mutableStateOf(NowPlaying.hasAccess(ctx)) }
    val spotify = remember { SpotifyBridge.isInstalled(ctx) }

    LaunchedEffect(Unit) {
        privilegedOk = withContext(Dispatchers.IO) {
            runCatching { NotificationAccess.privileged?.isPrivileged() == true }.getOrDefault(false)
        }
    }
    // Komut başka yerden (bilgisayar) çalıştırılınca sayfa kendiliğinden "verildi"ye döner.
    LaunchedEffect(Unit) {
        while (!granted) { delay(1_500); granted = NowPlaying.hasAccess(ctx) }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints {
            Column(
                Modifier.widthIn(max = 760.dp).heightIn(max = maxHeight - 32.dp).clip(RoundedCornerShape(32.dp))
                    .background(if (p.dark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7))
                    .verticalScroll(rememberScrollState())
                    .padding(26.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (granted) {
                    Text("Bildirim erişimi verildi", style = textStyle(24.sp, FontWeight.SemiBold, p.label))
                    Text(
                        "Çalan uygulamanın kapağı, başlığı ve kontrolleri artık burada görünür.",
                        style = textStyle(16.sp, FontWeight.Medium, p.secondaryLabel),
                    )
                    PillButton("Tamam", onDismiss, primary = true, modifier = Modifier.height(TouchTarget))
                } else {
                    Text("Araç bu ayarı gizliyor — ADB ile tek seferlik izin", style = textStyle(24.sp, FontWeight.SemiBold, p.label))
                    Text(
                        "DiLink, bildirim erişimi sayfasını açmıyor. Bilgisayarı aracın ADB'sine bağlayıp aşağıdaki komutu bir kez " +
                            "çalıştırın; izin uygulama kaldırılmadıkça kalır.",
                        style = textStyle(16.sp, FontWeight.Medium, p.secondaryLabel),
                    )
                    Box(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.fill).padding(16.dp),
                    ) {
                        SelectionContainer {
                            Text(command, style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 15.sp, color = p.label))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        PillButton(
                            if (copied) "Kopyalandı" else "Komutu kopyala",
                            { clipboard.setText(AnnotatedString(command)); copied = true },
                            primary = !privilegedOk, modifier = Modifier.height(TouchTarget),
                        )
                        if (privilegedOk) {
                            PillButton(
                                if (running) "Veriliyor…" else "Tek dokunuşla ver",
                                {
                                    if (!running) {
                                        running = true
                                        scope.launch {
                                            val ok = withContext(Dispatchers.IO) { NotificationAccess.grantWithShell(ctx) }
                                            running = false
                                            granted = ok
                                            result = if (ok) null else "Komut çalıştı ama erişim görünmüyor; bilgisayardan deneyin."
                                        }
                                    }
                                },
                                primary = true, enabled = !running, modifier = Modifier.height(TouchTarget),
                            )
                        }
                        // Bilgisayar yoksa: uygulama içi yerel ADB (kurulum yönergesi → tek dokunuşla ver).
                        if (!privilegedOk) {
                            com.bivaydi.premium.feature.media.adb.AdbGrantButton(
                                com.bivaydi.premium.feature.media.adb.AdbGrantKind.NotificationListener,
                                onGranted = { granted = true },
                            )
                        }
                    }
                    result?.let { Text(it, style = textStyle(15.sp, FontWeight.Medium, p.orange)) }
                    if (spotify) {
                        Text(
                            "Erişim olmadan da olur: Spotify → Ayarlar → \"Cihaz yayın durumu\"nu (Device Broadcast Status) açın; " +
                                "şarkı ve kontroller burada görünür.",
                            style = textStyle(15.sp, FontWeight.Medium, p.secondaryLabel),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        PillButton(
                            "Ayar sayfasını yeniden dene",
                            {
                                if (NotificationAccess.openSettings(ctx, preferDetail = true)) {
                                    NotificationAccess.markAwaiting()
                                    onDismiss()
                                } else {
                                    result = "Ayar sayfası açılamadı; komutu kullanın."
                                }
                            },
                            modifier = Modifier.height(TouchTarget),
                        )
                        if (spotify) PillButton("Spotify'ı aç", { SpotifyBridge.open(ctx); onDismiss() }, modifier = Modifier.height(TouchTarget))
                        PillButton("Kapat", onDismiss, modifier = Modifier.height(TouchTarget))
                    }
                }
            }
        }
    }
}
