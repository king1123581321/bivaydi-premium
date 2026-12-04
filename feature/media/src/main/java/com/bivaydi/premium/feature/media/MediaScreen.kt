package com.bivaydi.premium.feature.media

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.bivaydi.premium.core.ui.Caption
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.DiLinkColors
import com.bivaydi.premium.core.vehicle.DrivingSafetyPolicy
import com.bivaydi.premium.core.vehicle.model.VehicleState

private enum class MediaTab(val label: String, val url: String, val isVideo: Boolean) {
    YOUTUBE("YouTube", "https://m.youtube.com/", true),
    MUSIC("YT Music", "https://music.youtube.com/", false),
}

private const val PAUSE_VIDEOS_JS =
    "(function(){document.querySelectorAll('video').forEach(function(v){try{v.pause()}catch(e){}})})()"

/**
 * GMS'siz YouTube / YT Music: sistem WebView'i (Google Play Services gerekmez).
 * Video yalnızca [DrivingSafetyPolicy] izin verdiğinde görünür; araç hareketliyse
 * YouTube sekmesindeki videolar durdurulur ve görüntü opak bir katmanla kapatılır.
 * YT Music sesi sürerken de görüntü kapatılır (sürücü dikkat dağıtıcı içerik görmez).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MediaScreen(state: VehicleState, modifier: Modifier = Modifier) {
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

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            CupertinoSegmented(MediaTab.entries.map { it.label }, tab.ordinal, { tab = MediaTab.entries[it] })
            Caption(if (allowed) "Park: video serbest" else "Sürüş: görüntü kapalı", color = if (allowed) DiLinkColors.Green else DiLinkColors.Orange)
        }
        Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(32.dp)).background(DiLinkColors.Background)) {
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
            if (!allowed) {
                Box(
                    Modifier.fillMaxSize().background(DiLinkColors.Background),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Video yalnızca araç park hâlindeyken", style = MaterialTheme.typography.titleLarge,
                            color = DiLinkColors.TextPrimary, textAlign = TextAlign.Center)
                        Caption(
                            if (tab.isVideo) "Oynatma duraklatıldı." else "Müzik sesi devam eder; ekran güvenlik için kapalı.",
                            Modifier.padding(top = 8.dp),
                        )
                        Caption(
                            "Koşul: doğrulanmış P vitesi veya taze GPS fix'i ile ≤ ${DrivingSafetyPolicy.PARKED_MAX_SPEED_KMH.toInt()} km/s.",
                            Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
    }
}
