package com.bivaydi.premium.feature.media

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.viewinterop.AndroidView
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

private enum class MediaTab(val label: String, val url: String, val isVideo: Boolean) {
    YOUTUBE("YouTube", "https://m.youtube.com/", true),
    MUSIC("YT Music", "https://music.youtube.com/", false),
}

private const val PAUSE_VIDEOS_JS =
    "(function(){document.querySelectorAll('video').forEach(function(v){try{v.pause()}catch(e){}})})()"

/**
 * Medya: "Şimdi Çalınıyor" kahramanı + kaynak seçici + GMS'siz YouTube / YT Music (sistem WebView'i).
 *
 * Video yalnızca [DrivingSafetyPolicy] izin verdiğinde görünür (koşul değişmedi). Araç hareketliyse
 * YouTube sekmesindeki videolar durdurulur ve görüntü opak bir kilit paneliyle kapatılır; WebView
 * kompozisyonda kalır, böylece YT Music sesi sürer. Sürüşte ekran tek odaklıdır: kilit bilgisi + büyük ses kontrolleri.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MediaScreen(state: VehicleState, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    var tab by rememberSaveable { mutableStateOf(MediaTab.MUSIC) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }

    val allowed = DrivingSafetyPolicy.isVideoAllowed(
        source = state.snapshot.source,
        gear = state.snapshot.gear,
        oemSpeedKmh = state.snapshot.oemSpeedKmh,
        gpsSpeedKmh = state.gps?.speedKmh,
        gpsFixAgeMs = state.gpsFixAgeMs,
    )

    LaunchedEffect(allowed, tab, webView) {
        if (!allowed && tab.isVideo) webView?.evaluateJavascript(PAUSE_VIDEOS_JS, null)
    }
    LaunchedEffect(tab, webView) { webView?.loadUrl(tab.url) }
    BackHandler(enabled = canGoBack) { webView?.goBack() }
    DisposableEffect(Unit) { onDispose { webView?.destroy(); webView = null } }

    val metrics = LocalCarMetrics.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(metrics.gutter)) {
        // Park: kahraman kart üstte, altında video. Sürüş: kart kilit panelinin içine geçer (tek kontrol seti).
        AnimatedVisibility(
            visible = allowed,
            enter = expandVertically(appleSpring()) + fadeIn(appleSpring()),
            exit = shrinkVertically(appleSpring()) + fadeOut(appleSpring()),
        ) {
            NowPlayingCard(Modifier.fillMaxWidth().height(176.dp))
        }

        // Kaynak seçici + durum: tek satır, 64dp, iki uca hizalı.
        Row(Modifier.fillMaxWidth().height(TouchTarget), verticalAlignment = Alignment.CenterVertically) {
            CupertinoSegmented(MediaTab.entries.map { it.label }, tab.ordinal, { tab = MediaTab.entries[it] }, large = true)
            Box(Modifier.weight(1f))
            if (allowed) StatusBadge("Park · video açık", p.green) else StatusBadge("Sürüş · yalnız ses", p.orange)
        }

        Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(metrics.cardCorner)).background(Color.Black)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = true
                        setBackgroundColor(0xFF05070B.toInt())
                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val host = request.url.host.orEmpty()
                                // Yalnızca YouTube alan adlarında kal; intent:// ve Play Store yönlendirmelerini engelle.
                                return !(host.endsWith("youtube.com") || host.endsWith("google.com") || host.endsWith("youtu.be") || host.endsWith("gstatic.com"))
                            }
                            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                                canGoBack = view.canGoBack()
                            }
                        }
                        loadUrl(tab.url)
                        webView = this
                    }
                },
            )
            if (!allowed) DrivingLockPanel(state, tab.isVideo, Modifier.fillMaxSize())
        }
    }
}

/**
 * Sürüş kilidi: opak panel (WebView görünmez) · simge → başlık → tek satır neden · büyük ses kontrolleri.
 * Dipnot, kilidin ne zaman açılacağını söyler.
 */
@Composable
private fun DrivingLockPanel(state: VehicleState, videoTab: Boolean, modifier: Modifier) {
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
