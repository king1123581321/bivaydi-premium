package com.bivaydi.premium.feature.navigation

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import com.bivaydi.premium.core.vehicle.model.GpsSample

private class Map3DBridge(private val main: Handler, private val onReady: () -> Unit) {
    @JavascriptInterface fun onReady() { main.post { onReady() } }
}

/**
 * Gerçek 3D sürüş haritası: MapLibre GL JS + OpenFreeMap "liberty" (anahtarsız, OSM verisi).
 * 60° eğim, araç yönüne dönen takip kamerası, 3D binalar, parlak rota çizgisi, gece/gündüz paleti.
 * Salt görüntü: dokunma/sürükleme kapalı. WebGL için donanım hızlandırma gerekir.
 */
@Composable
fun Map3DPanel(
    gps: GpsSample?,
    route: List<Pair<Double, Double>>?,
    day: Boolean,
    modifier: Modifier = Modifier,
    overview: Boolean = false,
) {
    // Ekranda en fazla 2 canlı harita (bölünmüş ekran): sınır doluysa duran yer tutucu.
    LiveMapGate(modifier) { Map3DPanelLive(gps, route, day, modifier, overview) }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun Map3DPanelLive(
    gps: GpsSample?,
    route: List<Pair<Double, Double>>?,
    day: Boolean,
    modifier: Modifier,
    overview: Boolean,
) {
    var web by remember { mutableStateOf<WebView?>(null) }
    var ready by remember { mutableStateOf(false) }
    fun js(code: String) { web?.evaluateJavascript("window.bv3d && $code", null) }

    LaunchedEffect(ready, day) { if (ready) js("bv3d.setDay($day)") }
    LaunchedEffect(ready, overview) { if (ready) js("bv3d.setMode('${if (overview) "overview" else "follow"}')") }
    LaunchedEffect(ready, route) {
        if (!ready) return@LaunchedEffect
        val c = route
        if (c.isNullOrEmpty()) js("bv3d.setRoute([])")
        else {
            // WebView'e büyük dizi göndermemek için seyreltilmiş geometri.
            val step = maxOf(1, c.size / 2000)
            val s = c.filterIndexed { i, _ -> i % step == 0 || i == c.lastIndex }
            js("bv3d.setRoute(" + s.joinToString(",", "[", "]") { "[${it.first},${it.second}]" } + ")")
        }
    }
    LaunchedEffect(ready, gps) {
        val g = gps ?: return@LaunchedEffect
        if (ready) js("bv3d.setPosition(${g.latitude}, ${g.longitude}, ${g.bearing}, ${g.speedKmh})")
    }
    DisposableEffect(Unit) { onDispose { web?.destroy(); web = null } }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                // WebGL donanım hızlandırma ister (yazılım katmanında MapLibre siyah kalır).
                setLayerType(View.LAYER_TYPE_HARDWARE, null)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
                setBackgroundColor(if (day) 0xFFF2F2F7.toInt() else 0xFF000000.toInt())
                addJavascriptInterface(
                    Map3DBridge(Handler(Looper.getMainLooper())) { ready = true },
                    "BivaydiBridge",
                )
                val loader = WebViewAssetLoader.Builder()
                    .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(ctx))
                    .build()
                webViewClient = object : WebViewClientCompat() {
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                        loader.shouldInterceptRequest(request.url)
                }
                webChromeClient = object : android.webkit.WebChromeClient() {
                    override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                        android.util.Log.d("BivaydiWeb", "${m.messageLevel()} ${m.message()} @${m.lineNumber()}")
                        return true
                    }
                }
                // Kutu boyutu değişince (WebView ilk anda 0 yükseklikte açılabiliyor) haritayı yeniden ölçtür.
                addOnLayoutChangeListener { v, l, t, r, b, oldL, oldT, oldR, oldB ->
                    if (r - l != oldR - oldL || b - t != oldB - oldT) {
                        (v as WebView).evaluateJavascript("window.bv3d && bv3d.resize()", null)
                    }
                }
                loadUrl("https://appassets.androidplatform.net/assets/map3d.html")
                web = this
            }
        },
    )
}
