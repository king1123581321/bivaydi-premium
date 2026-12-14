package com.bivaydi.premium.feature.media

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import com.bivaydi.premium.core.ui.ContentFullScreen
import com.bivaydi.premium.core.ui.WebPageTokens
import com.bivaydi.premium.feature.media.web.FullScreenExitButton
import com.bivaydi.premium.feature.media.web.MediaWeb
import com.bivaydi.premium.feature.media.web.WebPage
import com.bivaydi.premium.feature.media.web.WebViewPool
import com.bivaydi.premium.feature.media.web.WebScripts
import com.bivaydi.premium.feature.media.web.WebTopBar
import com.bivaydi.premium.feature.media.music.MusicApp
import com.bivaydi.premium.feature.media.music.UnifiedNowPlaying
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.delay
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import com.bivaydi.premium.core.ui.PaneTokens
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.StatusBadge
import com.bivaydi.premium.core.ui.StatusGlyph
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.LocalCarMetrics
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.appleSpring
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.DrivingSafetyPolicy
import com.bivaydi.premium.core.vehicle.model.VehicleState

private enum class MediaTab(val id: String, val label: String, val url: String?, val isVideo: Boolean) {
    MUSIC_APP(MediaWeb.MUSIC_APP, "Müzik", null, false),
    NOW(MediaWeb.NOW, "Şimdi Çalınıyor", null, false),
    YOUTUBE(MediaWeb.YOUTUBE, "YouTube", "https://m.youtube.com/", true),
    MUSIC(MediaWeb.MUSIC, "YT Music", "https://music.youtube.com/", false),
}

/** Yalnız YouTube / Google alan adlarında kalınır (oturum açma dahil); diğer bağlantılar açılmaz. */
private fun youtubeHost(host: String): Boolean =
    host.endsWith("youtube.com") || host.endsWith("youtu.be") || host.endsWith("google.com") ||
        host.endsWith("google.com.tr") || host.endsWith("gstatic.com") || host.endsWith("googleusercontent.com") ||
        host.endsWith("ytimg.com") || host.endsWith("ggpht.com")

/**
 * Medya: "Müzik · Şimdi Çalınıyor · YouTube · YT Music". Müzik = yerel kitaplık (USB dahil) + Spotify + YT Music
 * ([MusicApp]); Şimdi Çalınıyor = hangi kaynak çalıyorsa birleşik büyük ekran ([UnifiedNowPlaying]). Web sekmeleri içerik alanının TAMAMINI kaplar: ince üst çubuk (geri,
 * yenile, sekme, durum, "Tam ekran") + kenardan kenara WebView. "Tam ekran" dock'u ve araç çubuğunu da gizler
 * ([ContentFullScreen]); çıkış geri tuşu ya da köşedeki yüzen düğme.
 *
 * Video kuralı değişmedi ([DrivingSafetyPolicy]; "Kilitler kapalı" açıksa izinli):
 *  - YouTube: izin yokken videolar durdurulur ve WebView opak "Video yalnızca P'de" paneliyle kapatılır.
 *  - YT Music (önce ses): izin yokken sayfa kullanılabilir kalır, ses sürer; sayfadaki video öğeleri görünmez yapılır.
 *  - Sayfanın kendi tam ekran videosu da aynı kurala tabidir.
 * WebView "Şimdi Çalınıyor" sekmesinde de kompozisyonda kalır (YT Music sesi kesilmez).
 */
private const val MEDIA_PAGE_KEY = "media"

@Composable
fun MediaScreen(state: VehicleState, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    // Arşiv kutucuğundan gelen istek ilk açılışta doğrudan kullanılır (önce başka sayfa yüklenmesin).
    val requested = remember { MediaTab.entries.firstOrNull { it.id == MediaWeb.pending.value } }
    var tab by rememberSaveable { mutableStateOf(requested ?: MediaTab.MUSIC_APP) }
    // Son açılan web sekmesi (WebView bunu yükler; "Şimdi Çalınıyor"a geçince sayfa korunur).
    var webTab by rememberSaveable { mutableStateOf(requested?.takeIf { it.url != null } ?: MediaTab.MUSIC) }
    // WebView ekran düzeyinde tutulur (WebViewPool): "Tam ekran" geçişi sayfayı kapatmaz/yeniden yüklemez.
    val page = WebViewPool.state(MEDIA_PAGE_KEY)
    val full by ContentFullScreen.active.collectAsState()
    val pending by MediaWeb.pending.collectAsState()

    val pendingUrl by MediaWeb.pendingUrl.collectAsState()

    LaunchedEffect(pending) {
        val req = pending ?: return@LaunchedEffect
        MediaTab.entries.firstOrNull { it.id == req }?.let { tab = it }
        MediaWeb.consume()
    }
    // Belirli adres isteği (Müzik → "YT Music'te ara"): sekme değişiminden sonra, WebView hazır olunca yüklenir.
    LaunchedEffect(pendingUrl, page.webView, webTab, tab) {
        val url = pendingUrl ?: return@LaunchedEffect
        val w = page.webView ?: return@LaunchedEffect
        if (tab.url == null || webTab != tab) return@LaunchedEffect
        w.loadUrl(url)
        MediaWeb.consumeUrl()
    }
    LaunchedEffect(tab) {
        if (tab.url != null && tab != webTab) {
            webTab = tab
            if (MediaWeb.pendingUrl.value == null) page.webView?.loadUrl(tab.url!!)
        }
        if (tab.url == null) ContentFullScreen.set(false)
    }
    DisposableEffect(Unit) {
        onDispose {
            ContentFullScreen.set(false)
            // Medya ekranından çıkınca sayfa kapanır (eski davranış); hemen geri gelinirse (yeniden kurulum) iptal edilir.
            WebViewPool.releaseLater(MEDIA_PAGE_KEY)
        }
    }

    val allowed = DrivingSafetyPolicy.isVideoAllowed(
        source = state.snapshot.source,
        gear = state.snapshot.gear,
        oemSpeedKmh = state.snapshot.oemSpeedKmh,
        gpsSpeedKmh = state.gps?.speedKmh,
        gpsFixAgeMs = state.gpsFixAgeMs,
    )
    // Kural her sayfa yüklemesinde ve sürüşte 2 sn'de bir yeniden uygulanır (tek sayfa uygulamada yeni video öğeleri).
    LaunchedEffect(allowed, webTab, page.webView, page.pageStamp) {
        val w = page.webView ?: return@LaunchedEffect
        if (allowed) { w.evaluateJavascript(WebScripts.SHOW_VIDEO, null); return@LaunchedEffect }
        if (page.customView != null) page.exitCustomView()
        while (true) {
            if (webTab.isVideo) w.evaluateJavascript(WebScripts.PAUSE_VIDEOS, null)
            w.evaluateJavascript(WebScripts.HIDE_VIDEO, null)
            delay(2_000)
        }
    }
    // Sayfanın kendi tam ekran videosu açılınca dock ve araç çubuğu da çekilir.
    LaunchedEffect(page.customView) { if (page.customView != null) ContentFullScreen.set(true) }
    // Geri: önce tam ekran, sonra sayfa geçmişi (son kaydedilen işleyici önceliklidir).
    BackHandler(enabled = tab.url != null && page.canGoBack && page.customView == null) { page.webView?.goBack() }
    BackHandler(enabled = page.customView != null) { page.exitCustomView() }
    BackHandler(enabled = full) { ContentFullScreen.set(false) }

    val metrics = LocalCarMetrics.current
    val corner by animateDpAsState(if (full) 0.dp else WebPageTokens.PageCorner, appleSpring(), label = "pageCorner")
    BoxWithConstraints(modifier) {
    // Dar bölmede (bölünmüş ekran) durum rozeti gizlenir, "Tam ekran" yalnız simge olur: çubuk taşmaz.
    val compact = maxWidth < PaneTokens.CompactWidth
    Column(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = !full,
            enter = expandVertically(appleSpring()) + fadeIn(appleSpring()),
            exit = shrinkVertically(appleSpring()) + fadeOut(appleSpring()),
        ) {
            WebTopBar(
                state = page,
                onBack = { page.webView?.goBack() },
                onFullScreen = { ContentFullScreen.set(true) },
                modifier = Modifier.padding(bottom = metrics.gutter),
                compact = compact,
                webControls = tab.url != null,
                center = {
                    CupertinoSegmented(MediaTab.entries.map { it.label }, tab.ordinal, { tab = MediaTab.entries[it] }, large = true)
                    Box(Modifier.weight(1f))
                },
                trailing = {
                    if (!compact) when {
                        allowed -> StatusBadge("Park · video açık", p.green)
                        tab.url == null -> StatusBadge("Sürüş · sade görünüm", p.orange)
                        webTab.isVideo -> StatusBadge("Sürüş · video kapalı", p.orange)
                        else -> StatusBadge("Sürüş · yalnız ses", p.orange)
                    }
                },
            )
        }

        Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(corner)).background(Color.Black)) {
            WebPage(MEDIA_PAGE_KEY, webTab.url!!, Modifier.fillMaxSize(), allowHost = ::youtubeHost)
            if (!allowed && webTab.isVideo) DrivingLockPanel(state, videoTab = true, Modifier.fillMaxSize())
            // "Müzik" ve "Şimdi Çalınıyor": WebView'in üstünde opak katman (sayfa ve ses arkada sürer).
            // Sürüşte (video izni yokken) sade kip: az liste, büyük kontroller; video hiç yok.
            val openYtWeb: (String) -> Unit = { url -> MediaWeb.requestUrl(MediaWeb.MUSIC, url) }
            androidx.compose.animation.AnimatedVisibility(
                visible = tab == MediaTab.MUSIC_APP,
                enter = fadeIn(appleSpring()), exit = fadeOut(appleSpring()),
            ) {
                MusicApp(
                    driving = !allowed,
                    onOpenNowPlaying = { tab = MediaTab.NOW },
                    onOpenYtWeb = openYtWeb,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = tab == MediaTab.NOW,
                enter = fadeIn(appleSpring()), exit = fadeOut(appleSpring()),
            ) {
                UnifiedNowPlaying(
                    driving = !allowed,
                    onOpenLibrary = { tab = MediaTab.MUSIC_APP },
                    onOpenYtWeb = openYtWeb,
                    modifier = Modifier.fillMaxSize().background(p.background),
                )
            }
            if (full) FullScreenExitButton { ContentFullScreen.set(false) }
        }
    }
    }
}

/**
 * Sürüş kilidi: opak panel (WebView görünmez) · simge → başlık → tek satır neden · büyük ses kontrolleri.
 * Dipnot, kilidin ne zaman açılacağını söyler.
 */
@Composable
internal fun DrivingLockPanel(state: VehicleState, videoTab: Boolean, modifier: Modifier) {
    val p = LocalApplePalette.current
    // Yalnızca açıklama metni için; izin koşulu DrivingSafetyPolicy'de, burada değiştirilmez.
    val moving = state.displaySpeedKmh > DrivingSafetyPolicy.PARKED_MAX_SPEED_KMH
    val why = if (moving) "Araç hareket hâlinde" else "P vitesi doğrulanamadı"
    val effect = if (videoTab) "oynatma duraklatıldı" else "ses sürüyor, görüntü kapalı"
    Box(modifier.background(p.background).appleMaterial(p, 36.dp)) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            StatusGlyph(p.orange, 72.dp) { VideoSlashGlyph(p.orange, Modifier.size(40.dp)) }
            Text(
                "Video yalnızca P'de",
                style = textStyle(28.sp, FontWeight.SemiBold, p.label), textAlign = TextAlign.Center,
                maxLines = 1, modifier = Modifier.padding(top = 16.dp),
            )
            Text(
                "$why · $effect",
                style = textStyle(17.sp, FontWeight.Medium, p.secondaryLabel), textAlign = TextAlign.Center,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp),
            )
            NowPlayingCard(Modifier.padding(top = 24.dp).widthIn(max = 960.dp).fillMaxWidth().height(184.dp))
            Text(
                "Kilit, doğrulanmış P vitesinde ya da taze GPS ile ≤ ${DrivingSafetyPolicy.PARKED_MAX_SPEED_KMH.toInt()} km/s'de açılır.",
                style = textStyle(14.sp, FontWeight.Medium, p.tertiaryLabel), textAlign = TextAlign.Center,
                maxLines = 2, modifier = Modifier.padding(top = 16.dp),
            )
        }
    }
}

/**
 * SF Symbols "play.rectangle + eğik çizgi" hissinde simge: yuvarlak uçlu ince çizgi,
 * eğik çizginin çevresi saydam boşlukla ayrılır (offscreen + Clear).
 */
@Composable
private fun VideoSlashGlyph(color: Color, modifier: Modifier) {
    Canvas(modifier.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
        val w = size.width
        val h = size.height
        val sw = w * 0.075f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color, topLeft = Offset(w * 0.08f, h * 0.2f), size = Size(w * 0.84f, h * 0.6f),
            cornerRadius = CornerRadius(w * 0.14f), style = stroke,
        )
        val play = Path().apply {
            moveTo(w * 0.42f, h * 0.37f)
            lineTo(w * 0.42f, h * 0.63f)
            lineTo(w * 0.63f, h * 0.5f)
            close()
        }
        drawPath(play, color, style = stroke)
        drawPath(play, color)
        val a = Offset(w * 0.12f, h * 0.08f)
        val b = Offset(w * 0.88f, h * 0.92f)
        drawLine(Color.Black, a, b, strokeWidth = sw * 3f, cap = StrokeCap.Round, blendMode = BlendMode.Clear)
        drawLine(color, a, b, strokeWidth = sw, cap = StrokeCap.Round)
    }
}
