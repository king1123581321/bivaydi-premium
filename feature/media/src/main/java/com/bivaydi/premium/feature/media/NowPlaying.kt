package com.bivaydi.premium.feature.media

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import com.bivaydi.premium.core.vehicle.nav.CarPlayGuidanceHub
import com.bivaydi.premium.core.vehicle.nav.CarPlayNotificationParser
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.LocalCarMetrics
import com.bivaydi.premium.core.ui.MinLabelSize
import com.bivaydi.premium.core.ui.carCard
import com.bivaydi.premium.core.ui.secondaryStyle
import com.bivaydi.premium.core.ui.titleStyle
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.RoundIconButton
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.textStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class NowPlayingState(
    val title: String,
    val artist: String,
    val appLabel: String?,
    val art: Bitmap?,
    val playing: Boolean,
    val durationMs: Long,
    val positionMs: Long,
    val positionAtMs: Long,
    val speed: Float,
)

/**
 * Herhangi bir uygulamanın (YT Music, Spotify, radyo, BYD müzik…) aktif medya oturumu.
 * Bildirim erişimi verildiğinde [NowPlayingListenerService] üzerinden doldurulur.
 */
object NowPlaying {
    private val _state = MutableStateFlow<NowPlayingState?>(null)
    val state: StateFlow<NowPlayingState?> = _state.asStateFlow()

    @Volatile internal var controller: MediaController? = null

    fun hasAccess(ctx: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

    fun openAccessSettings(ctx: Context) {
        runCatching { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    fun playPause() {
        val c = controller ?: return
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play()
    }
    /** Etkin medya oturumu var mı (bildirim erişimi verilmiş ve bir uygulama oturum açmış). */
    val hasSession: Boolean get() = controller != null
    /** Açık durdur / oynat (sesli komut); oturum yoksa false. */
    fun pause(): Boolean { val c = controller ?: return false; c.transportControls.pause(); return true }
    fun play(): Boolean { val c = controller ?: return false; c.transportControls.play(); return true }
    fun next() { controller?.transportControls?.skipToNext() }
    fun previous() { controller?.transportControls?.skipToPrevious() }

    internal fun publish(ctx: Context, c: MediaController?) {
        if (c == null) { _state.value = null; return }
        val md = c.metadata
        val ps = c.playbackState
        val label = runCatching {
            val pm = ctx.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(c.packageName, 0)).toString()
        }.getOrNull()
        _state.value = NowPlayingState(
            title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: "",
            artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: "",
            appLabel = label,
            art = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: md?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON),
            playing = ps?.state == PlaybackState.STATE_PLAYING,
            durationMs = md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L,
            positionMs = ps?.position ?: 0L,
            positionAtMs = ps?.lastPositionUpdateTime ?: 0L,
            speed = ps?.playbackSpeed ?: 1f,
        )
    }
}

/**
 * Bildirim dinleyicisi (uygulamanın TEK dinleyicisi):
 *  - medya oturumlarını izler (medya bildirimlerinin içeriğini okumaz/saklamaz);
 *  - yalnız navigasyon kaynaklarının (DiPlay `com.shihab.diplay`, AutoKit, Carlinkit, Google Haritalar —
 *    [CarPlayNotificationParser.isNavSource]) bildirimlerinden yönlendirmeyi [CarPlayGuidanceHub]'a ayrıştırır.
 *    Başka hiçbir uygulamanın bildirimi okunmaz; içerik yalnız bellekte (son 10, tanılama) tutulur.
 *  - (isteğe bağlı, varsayılan KAPALI) "Mesajları sesli oku" açıkken WhatsApp/SMS/Telegram bildiriminin başlık+metni
 *    [IncomingMessages] üzerinden yalnız seslendirilmek için iletilir; saklanmaz.
 *  - Uygulama Arşivi rozetleri: etkin bildirimlerin yalnız paket adı / süren-özet bayrağı / sayısı
 *    [com.bivaydi.premium.core.vehicle.notify.AppBadgeCounts]'a sayılır (başlık/metin okunmaz).
 */
class NowPlayingListenerService : NotificationListenerService() {
    private var msm: MediaSessionManager? = null
    private var current: MediaController? = null
    private val navHandler = android.os.Handler(android.os.Looper.getMainLooper())

    /**
     * Etkin navigasyon bildirimi varken 3 sn'de bir yeniden okunur: araç dururken mesafe değişmese de
     * bildirim hâlâ duruyorsa yönlendirme "taze" kalır; bildirim kaybolduysa yönlendirme bırakılır.
     */
    private val navRefresh = object : Runnable {
        override fun run() {
            val found = scanActiveNavNotifications()
            if (!found) CarPlayGuidanceHub.clear()
            if (found) navHandler.postDelayed(this, NAV_REFRESH_MS)
        }
    }

    private fun handleNav(sbn: StatusBarNotification): Boolean {
        if (!CarPlayNotificationParser.isNavSource(sbn.packageName)) return false
        val ex = sbn.notification?.extras ?: return false
        fun cs(key: String) = runCatching { ex.getCharSequence(key)?.toString() }.getOrNull()
        val g = CarPlayGuidanceHub.onNotification(
            key = sbn.key, packageName = sbn.packageName,
            title = cs(android.app.Notification.EXTRA_TITLE),
            text = cs(android.app.Notification.EXTRA_TEXT),
            subText = cs(android.app.Notification.EXTRA_SUB_TEXT),
            bigText = cs(android.app.Notification.EXTRA_BIG_TEXT),
            elapsedMs = android.os.SystemClock.elapsedRealtime(),
            wallMs = System.currentTimeMillis(),
        )
        return g != null
    }

    /** Etkin bildirimlerden navigasyon olanları yeniden okur; en az biri yönlendirme içeriyorsa true. */
    private fun scanActiveNavNotifications(): Boolean {
        val list = runCatching { activeNotifications }.getOrNull() ?: return false
        var found = false
        for (sbn in list) if (runCatching { handleNav(sbn) }.getOrDefault(false)) found = true
        return found
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        // Mesajları sesli okuma (varsayılan KAPALI): yalnız ayar açıkken ve yalnız mesajlaşma paketleri; saklanmaz.
        runCatching { IncomingMessages.onPosted(sbn) }
        // Uygulama Arşivi rozetleri: yalnız paket/bayrak/sayı (içerik okunmaz).
        runCatching { com.bivaydi.premium.core.vehicle.notify.AppBadgeCounts.publish(activeNotifications) }
        if (runCatching { handleNav(sbn) }.getOrDefault(false)) {
            navHandler.removeCallbacks(navRefresh)
            navHandler.postDelayed(navRefresh, NAV_REFRESH_MS)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        runCatching { com.bivaydi.premium.core.vehicle.notify.AppBadgeCounts.publish(activeNotifications) }
        val key = sbn?.key ?: return
        if (CarPlayNotificationParser.isNavSource(sbn.packageName)) CarPlayGuidanceHub.onRemoved(key)
    }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = NowPlaying.publish(this@NowPlayingListenerService, current)
        override fun onPlaybackStateChanged(state: PlaybackState?) = NowPlaying.publish(this@NowPlayingListenerService, current)
        override fun onSessionDestroyed() = pick(msm?.getActiveSessions(component()))
    }
    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { pick(it) }

    private fun component() = ComponentName(this, NowPlayingListenerService::class.java)

    private fun pick(list: List<MediaController>?) {
        val next = list?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list?.firstOrNull()
        if (next?.sessionToken != current?.sessionToken) {
            runCatching { current?.unregisterCallback(callback) }
            current = next
            runCatching { next?.registerCallback(callback) }
        }
        NowPlaying.controller = current
        NowPlaying.publish(this, current)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        runCatching {
            val m = getSystemService(MediaSessionManager::class.java)
            msm = m
            m.addOnActiveSessionsChangedListener(sessionsListener, component())
            pick(m.getActiveSessions(component()))
        }
        if (runCatching { scanActiveNavNotifications() }.getOrDefault(false)) navHandler.postDelayed(navRefresh, NAV_REFRESH_MS)
        runCatching { com.bivaydi.premium.core.vehicle.notify.AppBadgeCounts.publish(activeNotifications) }
    }

    override fun onListenerDisconnected() {
        runCatching { msm?.removeOnActiveSessionsChangedListener(sessionsListener) }
        runCatching { current?.unregisterCallback(callback) }
        current = null
        NowPlaying.controller = null
        NowPlaying.publish(this, null)
        navHandler.removeCallbacks(navRefresh)
        CarPlayGuidanceHub.clear()
        com.bivaydi.premium.core.vehicle.notify.AppBadgeCounts.clear()
        super.onListenerDisconnected()
    }

    private companion object {
        const val NAV_REFRESH_MS = 3_000L
    }
}

/**
 * "Şimdi Çalınıyor" kahraman kartı: kapak · (etiket → başlık → sanatçı → ilerleme) · büyük kontroller.
 * Kontroller ≥64dp (geniş kartta oynat 80dp, ters renkli). Yüksekliği çağıran verir (≈180–220dp).
 * Genişlik < [WIDE_MIN] ise iki satırlı yerleşim: kapak + başlık üstte, kontroller + ilerleme altta.
 * Durumlar: çalıyor / erişim yok (açıklama + "Erişim ver") / çalan yok (pasif kontroller).
 */
@Composable
fun NowPlayingCard(modifier: Modifier = Modifier, onOpenMedia: (() -> Unit)? = null) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val np by NowPlaying.state.collectAsState()
    var now by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(np?.playing) {
        while (np?.playing == true) { now = android.os.SystemClock.elapsedRealtime(); delay(500) }
    }
    val s = np?.takeIf { it.title.isNotBlank() }
    val hasAccess = s != null || NowPlaying.hasAccess(ctx)
    val pos = s?.takeIf { it.durationMs > 0 }?.let {
        (if (it.playing) it.positionMs + ((now - it.positionAtMs) * it.speed).toLong() else it.positionMs).coerceIn(0L, it.durationMs)
    }
    BoxWithConstraints(
        modifier.appleMaterial(p, 36.dp).then(if (onOpenMedia != null) Modifier.clickable(onClick = onOpenMedia) else Modifier).padding(20.dp),
    ) {
        val wide = maxWidth >= WIDE_MIN
        val trailing: @Composable () -> Unit = {
            if (!hasAccess) {
                PillButton("Erişim ver", { NowPlaying.openAccessSettings(ctx) }, primary = true, modifier = Modifier.height(TouchTarget))
            } else {
                TransportControls(s, if (wide) LocalCarMetrics.current.primaryTarget else TouchTarget)
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Artwork(s, Modifier.fillMaxHeight().aspectRatio(1f))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Info(s, hasAccess, bodyLines = 2)
                    if (s != null && pos != null) Progress(pos, s.durationMs, Modifier.padding(top = 12.dp))
                }
                trailing()
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Artwork(s, Modifier.size(72.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) { Info(s, hasAccess, bodyLines = 1) }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (!hasAccess) Box(Modifier.weight(1f))
                    trailing()
                    if (s != null && pos != null) Progress(pos, s.durationMs, Modifier.weight(1f))
                }
            }
        }
    }
}

/** Bu genişliğin altında kart iki satıra geçer (kontroller ≥64dp kalır, başlık sıkışmaz). */
private val WIDE_MIN = 680.dp

/** Kapak (eşmerkezli köşe: kart 36 − iç boşluk 20 = 16dp). Kapak yoksa: çalıyorsa renkli, değilse nötr yer tutucu. */
@Composable
private fun Artwork(s: NowPlayingState?, modifier: Modifier) {
    val p = LocalApplePalette.current
    Box(
        modifier.clip(RoundedCornerShape(16.dp))
            .background(if (s != null) Brush.linearGradient(listOf(p.pink, p.indigo, p.blue)) else Brush.linearGradient(listOf(p.fill, p.fill))),
        contentAlignment = Alignment.Center,
    ) {
        val art = s?.art
        if (art != null) Image(art.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Icon(Icons.Rounded.MusicNote, null, tint = if (s != null) Color.White else p.tertiaryLabel, modifier = Modifier.fillMaxSize(0.4f))
    }
}

/** Etiket → başlık → ikincil satır (3 boyut: 14 / 28 / 17sp). */
@Composable
private fun Info(s: NowPlayingState?, hasAccess: Boolean, bodyLines: Int) {
    val p = LocalApplePalette.current
    Text(
        (s?.appLabel ?: "Şimdi çalınıyor").uppercase(),
        style = eyebrow(MinLabelSize, p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
    val (title, body) = when {
        s != null -> s.title to s.artist
        !hasAccess -> "Müziği buradan yönetin" to "Bildirim erişimi verin; çalan uygulamanın kapağı, başlığı ve kontrolleri burada görünür."
        else -> "Çalan bir şey yok" to "Müzik başlatınca kapak ve kontroller burada görünür."
    }
    Text(title, style = textStyle(28.sp, FontWeight.SemiBold, p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (body.isNotBlank()) {
        Text(body, style = textStyle(17.sp, FontWeight.Medium, p.secondaryLabel), maxLines = bodyLines, overflow = TextOverflow.Ellipsis)
    }
}

/** İnce ilerleme çubuğu + geçen / kalan süre (eşit genişlikli rakamlar). */
@Composable
private fun Progress(posMs: Long, durationMs: Long, modifier: Modifier) {
    val p = LocalApplePalette.current
    val f = (posMs.toFloat() / durationMs).coerceIn(0f, 1f)
    Column(modifier) {
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(p.surfaceElevated)) {
            Box(Modifier.fillMaxWidth(f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(p.blue))
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text(clockOf(posMs), style = textStyle(MinLabelSize, FontWeight.Medium, p.secondaryLabel), maxLines = 1)
            Box(Modifier.weight(1f))
            Text("−" + clockOf(durationMs - posMs), style = textStyle(MinLabelSize, FontWeight.Medium, p.secondaryLabel), maxLines = 1)
        }
    }
}

/**
 * Önceki / Oynat-Duraklat / Sonraki; çalan yoksa pasif (gri) görünür.
 * Spec: ileri/geri ikincil (56dp, SurfaceElevated), oynat birincil (64–72dp, AccentPrimary).
 */
@Composable
private fun TransportControls(s: NowPlayingState?, playSize: Dp, modifier: Modifier = Modifier, spread: Boolean = false) {
    val enabled = s != null
    val playing = s?.playing == true
    val secondary = LocalCarMetrics.current.secondaryTarget
    Row(
        modifier,
        horizontalArrangement = if (spread) Arrangement.SpaceEvenly else Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundIconButton(Icons.Rounded.SkipPrevious, "Önceki", { NowPlaying.previous() }, size = secondary, enabled = enabled)
        RoundIconButton(
            if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            if (playing) "Duraklat" else "Oynat",
            { NowPlaying.playPause() },
            size = playSize, filled = true, enabled = enabled,
        )
        RoundIconButton(Icons.Rounded.SkipNext, "Sonraki", { NowPlaying.next() }, size = secondary, enabled = enabled)
    }
}

/**
 * Dikey "Şimdi Çalınıyor" kartı (ana ekranın %35 sütunu): kapak üstte, başlık/sanatçı, ilerleme, kontroller altta.
 * Ölçüler [LocalCarMetrics]'ten (kart köşesi/iç boşluk, 20/15sp başlık/ikincil, 56/72dp kontroller).
 * Durumlar: çalıyor / erişim yok (açıklama + "Erişim ver") / çalan yok (zarif yer tutucu, pasif kontroller).
 */
@Composable
fun NowPlayingPanel(modifier: Modifier = Modifier, onOpenMedia: (() -> Unit)? = null) {
    val p = LocalApplePalette.current
    val m = LocalCarMetrics.current
    val ctx = LocalContext.current
    val np by NowPlaying.state.collectAsState()
    var now by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(np?.playing) {
        while (np?.playing == true) { now = android.os.SystemClock.elapsedRealtime(); delay(500) }
    }
    val s = np?.takeIf { it.title.isNotBlank() }
    val hasAccess = s != null || NowPlaying.hasAccess(ctx)
    val pos = s?.takeIf { it.durationMs > 0 }?.let {
        (if (it.playing) it.positionMs + ((now - it.positionAtMs) * it.speed).toLong() else it.positionMs).coerceIn(0L, it.durationMs)
    }
    Column(
        modifier.carCard(p, m).then(if (onOpenMedia != null) Modifier.clickable(onClick = onOpenMedia) else Modifier)
            .padding(m.cardPadding),
        verticalArrangement = Arrangement.spacedBy(m.gutter),
    ) {
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            Artwork(s, Modifier.aspectRatio(1f))
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                (s?.appLabel ?: "Şimdi çalınıyor").uppercase(),
                style = eyebrow(m.labelSize, p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val (title, body) = when {
                s != null -> s.title to s.artist
                !hasAccess -> "Müziği buradan yönetin" to "Bildirim erişimi verin; kapak ve kontroller burada görünür."
                else -> "Çalan bir şey yok" to "Müzik başlatınca burada görünür."
            }
            Text(title, style = m.titleStyle(p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(body.ifBlank { " " }, style = m.secondaryStyle(p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (s != null && pos != null) Progress(pos, s.durationMs, Modifier.fillMaxWidth())
        if (!hasAccess) {
            PillButton(
                "Erişim ver", { NowPlaying.openAccessSettings(ctx) }, primary = true,
                modifier = Modifier.fillMaxWidth().height(TouchTarget),
            )
        } else {
            TransportControls(s, m.primaryTarget, Modifier.fillMaxWidth(), spread = true)
        }
    }
}

/** m:ss (saat aşınca s:mm:ss). */
private fun clockOf(ms: Long): String {
    val t = (ms / 1000).coerceAtLeast(0)
    return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, t / 60 % 60, t % 60) else "%d:%02d".format(t / 60, t % 60)
}
