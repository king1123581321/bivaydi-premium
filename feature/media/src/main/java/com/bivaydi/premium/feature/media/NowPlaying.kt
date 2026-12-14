package com.bivaydi.premium.feature.media

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.KeyEvent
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
import com.bivaydi.premium.core.ui.StatusBadge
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
    val album: String = "",
    val source: NowPlayingSource = NowPlayingSource.SESSION,
    /** Oturumun sahibi uygulama (SESSION: medya oturumunun paketi; Spotify yayını: Spotify; LOCAL: bu uygulama). */
    val packageName: String? = null,
)

/**
 * Çalan bilginin kaynağı: bildirim erişimiyle medya oturumu, (izinsiz) Spotify yayını ya da bu uygulamanın kendi
 * yerel müzik oynatıcısı ([LOCAL], Müzik → `music.MusicPlayer`; erişim gerekmez).
 */
enum class NowPlayingSource { SESSION, SPOTIFY_BROADCAST, LOCAL }

/** Yerel müzik oynatıcısının denetimi (Müzik uygulaması bağlanınca [NowPlaying.local] olarak kaydeder). */
interface LocalTransport {
    fun playPause()
    fun play()
    fun pause()
    fun next()
    fun previous()
    fun seekTo(positionMs: Long)
}

/**
 * Herhangi bir uygulamanın (YT Music, Spotify, radyo, BYD müzik…) aktif medya oturumu.
 * İki kaynak birleştirilir ([NowPlayingMerge]):
 *  - bildirim erişimi verildiyse [NowPlayingListenerService] (tüm uygulamalar, tam kontrol);
 *  - erişim olmadan da [SpotifyBridge] (Spotify'da "Cihaz yayın durumu" açıksa).
 * Kontroller: MediaController varsa onunla; yoksa [AudioManager.dispatchMediaKeyEvent] ile etkin medya oturumuna
 * (son çalan uygulama — Spotify dahil) medya tuşu gönderilir.
 */
object NowPlaying {
    private val _state = MutableStateFlow<NowPlayingState?>(null)
    val state: StateFlow<NowPlayingState?> = _state.asStateFlow()

    @Volatile internal var controller: MediaController? = null
    @Volatile private var appContext: Context? = null
    private var sessionState: NowPlayingState? = null
    private var spotifyState: NowPlayingState? = null
    private var localState: NowPlayingState? = null

    /** Yerel müzik oynatıcısı (Müzik). Gösterilen kaynak [NowPlayingSource.LOCAL] iken tüm kontroller buraya gider. */
    @Volatile var local: LocalTransport? = null

    private fun localShown(): LocalTransport? = local?.takeIf { _state.value?.source == NowPlayingSource.LOCAL }

    /** Medya tuşları için uygulama bağlamı ([SpotifyBridge.start] bağlar). */
    fun attach(ctx: Context) { appContext = ctx.applicationContext }

    fun hasAccess(ctx: Context): Boolean =
        runCatching { NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName) }.getOrDefault(false)

    /** "Erişim ver": ayar sayfası; DiLink gizliyorsa ADB yönergesi ([NotificationAccess]). */
    fun openAccessSettings(ctx: Context) = NotificationAccess.request(ctx)

    /** Etkin medya oturumuna medya tuşu (basış + bırakış). Bağlam yoksa false. */
    fun dispatchMediaKey(code: Int): Boolean {
        val ctx = appContext ?: return false
        return runCatching {
            val am = ctx.getSystemService(AudioManager::class.java) ?: return false
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            true
        }.getOrDefault(false)
    }

    /**
     * Gösterilen parçayı yöneten denetleyici: ekranda Spotify yayını varken denetleyici başka bir uygulamanınsa
     * kullanılmaz (tuş, şu an çalan Spotify'a gitsin).
     */
    private fun activeController(): MediaController? {
        val c = controller ?: return null
        val shown = _state.value
        if (shown?.source == NowPlayingSource.LOCAL) return null
        return if (shown?.source == NowPlayingSource.SPOTIFY_BROADCAST && c.packageName != SpotifyBroadcast.PACKAGE) null else c
    }

    fun playPause() {
        localShown()?.let { it.playPause(); return }
        val c = activeController()
        if (c != null) {
            if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play()
            return
        }
        if (dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) && _state.value?.source == NowPlayingSource.SPOTIFY_BROADCAST) {
            SpotifyBridge.optimisticToggle()
        }
    }
    /** Etkin medya oturumu var mı (bildirim erişimiyle bir uygulamanın oturumu ya da yerel Müzik oynatıcısı). */
    val hasSession: Boolean get() = controller != null || localShown() != null
    /** Açık durdur / oynat (sesli komut); oturum yoksa false (çağıran medya tuşuna düşer). */
    fun pause(): Boolean {
        localShown()?.let { it.pause(); return true }
        val c = activeController() ?: controller ?: return false; c.transportControls.pause(); return true
    }
    fun play(): Boolean {
        localShown()?.let { it.play(); return true }
        val c = activeController() ?: controller ?: return false; c.transportControls.play(); return true
    }
    /** Konuma atla (Şimdi Çalınıyor ilerleme çubuğu). Denetleyici yoksa (yalnız Spotify yayını) false. */
    fun seekTo(positionMs: Long): Boolean {
        localShown()?.let { it.seekTo(positionMs); return true }
        val c = activeController() ?: return false
        c.transportControls.seekTo(positionMs.coerceAtLeast(0L))
        return true
    }
    /** İlerleme çubuğu sürüklenebilir mi (yerel ya da denetleyicisi olan oturum). */
    val canSeek: Boolean get() = localShown() != null || activeController()?.let {
        (it.playbackState?.actions ?: 0L) and PlaybackState.ACTION_SEEK_TO != 0L
    } == true
    /** Gösterilen oturumun sıra listesi (uygulama yayınlıyorsa; ör. bazı müzik uygulamaları). */
    internal fun sessionQueue(): List<android.media.session.MediaSession.QueueItem> =
        activeController()?.let { runCatching { it.queue }.getOrNull() }.orEmpty()
    internal fun skipToQueueItem(id: Long) { activeController()?.transportControls?.skipToQueueItem(id) }
    fun next() {
        localShown()?.let { it.next(); return }
        val c = activeController()
        if (c != null) c.transportControls.skipToNext() else dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
    }
    fun previous() {
        localShown()?.let { it.previous(); return }
        val c = activeController()
        if (c != null) c.transportControls.skipToPrevious() else dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
    }

    @Synchronized
    internal fun publish(ctx: Context, c: MediaController?) {
        sessionState = if (c == null) null else sessionOf(ctx, c)
        merge()
    }

    @Synchronized
    internal fun publishSpotify(s: NowPlayingState?) {
        spotifyState = s
        merge()
    }

    /** Yerel Müzik oynatıcısının durumu (kuyruk boşsa null). */
    @Synchronized
    fun publishLocal(s: NowPlayingState?) {
        localState = s
        merge()
    }

    private fun merge() {
        _state.value = NowPlayingMerge.pick(sessionState, spotifyState, localState, appContext?.packageName)
    }

    private fun sessionOf(ctx: Context, c: MediaController): NowPlayingState {
        val md = c.metadata
        val ps = c.playbackState
        val label = runCatching {
            val pm = ctx.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(c.packageName, 0)).toString()
        }.getOrNull()
        return NowPlayingState(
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
            album = md?.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: "",
            source = NowPlayingSource.SESSION,
            packageName = c.packageName,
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
 * Durumlar: çalıyor (oturum ya da Spotify yayını; erişim yoksa küçük "Tam kontrol için erişim ver" bağlantısı) /
 * erişim yok + Spotify kurulu ("Cihaz yayın durumu" ipucu, medya tuşlu kontroller, "Spotify'ı aç") /
 * erişim yok + Spotify yok ("Erişim ver") / çalan yok (kontroller medya tuşuyla son çalan uygulamaya gider).
 */
@Composable
fun NowPlayingCard(modifier: Modifier = Modifier, onOpenMedia: (() -> Unit)? = null) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val np by NowPlaying.state.collectAsState()
    val now = rememberPlaybackNow(np?.playing == true)
    val s = np?.takeIf { it.title.isNotBlank() }
    val hasAccess = NowPlaying.hasAccess(ctx)
    val spotify = rememberSpotifyInstalled()
    val pos = s?.takeIf { it.durationMs > 0 }?.let { PlaybackClock.positionAt(it.positionMs, it.positionAtMs, it.playing, it.speed, it.durationMs, now) }
    // Erişim yok, Spotify yok, çalan yok: eski "Erişim ver" çağrısı (tek yol).
    val needsAccessCta = s == null && !hasAccess && !spotify
    BoxWithConstraints(
        modifier.appleMaterial(p, 36.dp).then(if (onOpenMedia != null) Modifier.clickable(onClick = onOpenMedia) else Modifier).padding(20.dp),
    ) {
        val wide = maxWidth >= WIDE_MIN
        val controlSize = if (wide) LocalCarMetrics.current.primaryTarget else TouchTarget
        val trailing: @Composable () -> Unit = {
            when {
                needsAccessCta ->
                    PillButton("Erişim ver", { NowPlaying.openAccessSettings(ctx) }, primary = true, modifier = Modifier.height(TouchTarget))
                s == null && !hasAccess && wide ->
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        TransportControls(null, TouchTarget)
                        PillButton("Spotify'ı aç", { SpotifyBridge.open(ctx) }, primary = true)
                    }
                else -> TransportControls(s, controlSize)
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Artwork(s, Modifier.fillMaxHeight().aspectRatio(1f))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Info(s, hasAccess, spotify, bodyLines = 2)
                    if (s != null && pos != null) Progress(pos, s.durationMs, Modifier.padding(top = 12.dp))
                }
                trailing()
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Artwork(s, Modifier.size(72.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) { Info(s, hasAccess, spotify, bodyLines = 1) }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (needsAccessCta) Box(Modifier.weight(1f))
                    trailing()
                    when {
                        s != null && pos != null -> Progress(pos, s.durationMs, Modifier.weight(1f))
                        s == null && !hasAccess && spotify -> {
                            Box(Modifier.weight(1f))
                            PillButton("Spotify'ı aç", { SpotifyBridge.open(ctx) }, primary = true, modifier = Modifier.height(TouchTarget))
                        }
                    }
                }
            }
        }
    }
}

/** Bu genişliğin altında kart iki satıra geçer (kontroller ≥64dp kalır, başlık sıkışmaz). */
private val WIDE_MIN = 680.dp

/** Çalarken yarım saniyede bir ilerleyen elapsedRealtime (ilerleme çubuğu için yerel sayaç). */
@Composable
private fun rememberPlaybackNow(playing: Boolean): Long {
    var now by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(playing) {
        now = android.os.SystemClock.elapsedRealtime()
        while (playing) { delay(500); now = android.os.SystemClock.elapsedRealtime() }
    }
    return now
}

/** Spotify kurulu mu (ekran açılışında bir kez bakılır). */
@Composable
internal fun rememberSpotifyInstalled(): Boolean {
    val ctx = LocalContext.current
    return remember { SpotifyBridge.isInstalled(ctx) }
}

/** Erişim yokken ikincil, küçük bağlantı: bildirim erişimi (tam kontrol: tüm uygulamalar, kapak, konum). */
@Composable
internal fun FullAccessLink(modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    Text(
        "Tam kontrol için erişim ver",
        style = textStyle(MinLabelSize, FontWeight.SemiBold, p.blue), maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = modifier.clip(RoundedCornerShape(50)).clickable { NowPlaying.openAccessSettings(ctx) }
            .padding(horizontal = 8.dp, vertical = 6.dp),
    )
}

/** Üst satır: kaynak (Spotify yayınıysa yeşil "Spotify" rozeti, değilse uygulama adı) · erişim yoksa küçük bağlantı. */
@Composable
internal fun SourceRow(s: NowPlayingState?, hasAccess: Boolean, showLink: Boolean, labelSize: androidx.compose.ui.unit.TextUnit = MinLabelSize) {
    val p = LocalApplePalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (s?.source == NowPlayingSource.SPOTIFY_BROADCAST) {
            StatusBadge("Spotify", p.green)
        } else {
            Text(
                (s?.appLabel ?: "Şimdi çalınıyor").uppercase(),
                style = eyebrow(labelSize, p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        if (!hasAccess && showLink) {
            Box(Modifier.weight(1f))
            FullAccessLink()
        }
    }
}

/** Erişim yokken, çalan da yokken gösterilecek başlık / açıklama. */
internal fun idleTexts(hasAccess: Boolean, spotify: Boolean, long: Boolean): Pair<String, String> = when {
    hasAccess -> "Çalan bir şey yok" to if (long) "Müzik başlatınca kapak ve kontroller burada görünür." else "Müzik başlatınca burada görünür."
    spotify -> "Müziği buradan yönetin" to if (long) "Spotify → Ayarlar → \"Cihaz yayın durumu\"nu açın; şarkı ve kapak burada görünür."
        else "Spotify'da \"Cihaz yayın durumu\"nu açın"
    else -> "Müziği buradan yönetin" to if (long) "Bildirim erişimi verin; çalan uygulamanın kapağı, başlığı ve kontrolleri burada görünür."
        else "Bildirim erişimi verin"
}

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
        val img = remember(art) { art?.let { runCatching { it.asImageBitmap() }.getOrNull() } }
        if (img != null) Image(img, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Icon(Icons.Rounded.MusicNote, null, tint = if (s != null) Color.White else p.tertiaryLabel, modifier = Modifier.fillMaxSize(0.4f))
    }
}

/** Etiket → başlık → ikincil satır (3 boyut: 14 / 28 / 17sp). */
@Composable
private fun Info(s: NowPlayingState?, hasAccess: Boolean, spotify: Boolean, bodyLines: Int) {
    val p = LocalApplePalette.current
    // Bağlantı: çalan bir şey varken (Spotify yayını) ya da Spotify ipucu gösterilirken; tek yol "Erişim ver" ise gerek yok.
    SourceRow(s, hasAccess, showLink = s != null || spotify)
    val (title, body) = if (s != null) s.title to s.artist else idleTexts(hasAccess, spotify, long = true)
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
 * Önceki / Oynat-Duraklat / Sonraki.
 * Spec: ileri/geri ikincil (56dp, SurfaceElevated), oynat birincil (64–72dp, AccentPrimary).
 * Çalan bilinmiyorsa da etkindir: denetleyici yoksa medya tuşu son çalan uygulamaya (Spotify dahil) gider.
 */
@Composable
private fun TransportControls(s: NowPlayingState?, playSize: Dp, modifier: Modifier = Modifier, spread: Boolean = false) {
    val playing = s?.playing == true
    val secondary = LocalCarMetrics.current.secondaryTarget
    Row(
        modifier,
        horizontalArrangement = if (spread) Arrangement.SpaceEvenly else Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundIconButton(Icons.Rounded.SkipPrevious, "Önceki", { NowPlaying.previous() }, size = secondary)
        RoundIconButton(
            if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            if (playing) "Duraklat" else "Oynat",
            { NowPlaying.playPause() },
            size = playSize, filled = true,
        )
        RoundIconButton(Icons.Rounded.SkipNext, "Sonraki", { NowPlaying.next() }, size = secondary)
    }
}

/**
 * Dikey "Şimdi Çalınıyor" kartı (ana ekranın %35 sütunu): kapak üstte, başlık/sanatçı, ilerleme, kontroller altta.
 * Ölçüler [LocalCarMetrics]'ten (kart köşesi/iç boşluk, 20/15sp başlık/ikincil, 56/72dp kontroller).
 * Durumlar [NowPlayingCard] ile aynı.
 */
@Composable
fun NowPlayingPanel(modifier: Modifier = Modifier, onOpenMedia: (() -> Unit)? = null) {
    val p = LocalApplePalette.current
    val m = LocalCarMetrics.current
    val ctx = LocalContext.current
    val np by NowPlaying.state.collectAsState()
    val now = rememberPlaybackNow(np?.playing == true)
    val s = np?.takeIf { it.title.isNotBlank() }
    val hasAccess = NowPlaying.hasAccess(ctx)
    val spotify = rememberSpotifyInstalled()
    val pos = s?.takeIf { it.durationMs > 0 }?.let { PlaybackClock.positionAt(it.positionMs, it.positionAtMs, it.playing, it.speed, it.durationMs, now) }
    val needsAccessCta = s == null && !hasAccess && !spotify
    Column(
        modifier.carCard(p, m).then(if (onOpenMedia != null) Modifier.clickable(onClick = onOpenMedia) else Modifier)
            .padding(m.cardPadding),
        verticalArrangement = Arrangement.spacedBy(m.gutter),
    ) {
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            Artwork(s, Modifier.aspectRatio(1f))
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SourceRow(s, hasAccess = true, showLink = false, labelSize = m.labelSize)
            val (title, body) = if (s != null) s.title to s.artist else idleTexts(hasAccess, spotify, long = false)
            Text(title, style = m.titleStyle(p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(body.ifBlank { " " }, style = m.secondaryStyle(p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (s != null && pos != null) Progress(pos, s.durationMs, Modifier.fillMaxWidth())
        if (needsAccessCta) {
            PillButton(
                "Erişim ver", { NowPlaying.openAccessSettings(ctx) }, primary = true,
                modifier = Modifier.fillMaxWidth().height(TouchTarget),
            )
        } else {
            TransportControls(s, m.primaryTarget, Modifier.fillMaxWidth(), spread = true)
            if (s == null && !hasAccess) {
                PillButton("Spotify'ı aç", { SpotifyBridge.open(ctx) }, primary = true, modifier = Modifier.fillMaxWidth().height(TouchTarget))
            }
            if (!hasAccess) FullAccessLink(Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

/** m:ss (saat aşınca s:mm:ss). */
private fun clockOf(ms: Long): String {
    val t = (ms / 1000).coerceAtLeast(0)
    return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, t / 60 % 60, t % 60) else "%d:%02d".format(t / 60, t % 60)
}
