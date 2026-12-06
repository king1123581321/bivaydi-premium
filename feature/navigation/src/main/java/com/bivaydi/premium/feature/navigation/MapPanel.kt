package com.bivaydi.premium.feature.navigation

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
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

private class PanelBridge(
    private val main: Handler,
    private val onReady: () -> Unit,
    private val onTile: () -> Unit = {},
) {
    @JavascriptInterface fun onReady() { main.post { onReady() } }
    /** İlk harita karosu yüklendi (map.html); gösterge penceresinin "harita çiziyor" sinyali. */
    @JavascriptInterface fun onTileLoaded() { main.post { onTile() } }
    @JavascriptInterface fun onMapTap(lat: Double, lon: Double) = Unit
    @JavascriptInterface fun onStationRoute(index: Int) = Unit
    @JavascriptInterface fun onFollowChanged(f: Boolean) = Unit
}

/** [com.bivaydi.premium.core.ui.LocalMapFrameReporter] kaynak adı: Leaflet WebView haritası. */
const val MAP_SOURCE_LEAFLET = "leaflet"

/** `[[enlem,boylam],…]` — haritanın `bv.setHazards` girdisi (en fazla 500 nokta). */
internal fun hazardsJson(points: List<Pair<Double, Double>>): String =
    points.take(500).joinToString(",", "[", "]") { String.format(java.util.Locale.US, "[%.6f,%.6f]", it.first, it.second) }

/**
 * Salt izleme amaçlı canlı harita (launcher "Bölünmüş" düzeni ve gösterge tasarımları).
 * Aynı Leaflet + OSM sayfasını panel modunda kullanır: sürükleme kapalı, araç takip edilir.
 */
@Composable
fun MapPanel(
    gps: GpsSample?,
    routeCoords: List<Pair<Double, Double>>?,
    day: Boolean,
    modifier: Modifier = Modifier,
    zoom: Int = 16,
    /** Bozuk yol hafızasındaki noktalar (yalnız yerel); haritada küçük turuncu noktalar. */
    hazards: List<Pair<Double, Double>> = emptyList(),
) {
    // Ekranda en fazla 2 canlı harita (bölünmüş ekran): sınır doluysa duran yer tutucu.
    LiveMapGate(modifier) { MapPanelLive(gps, routeCoords, day, modifier, zoom, hazards) }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun MapPanelLive(
    gps: GpsSample?,
    routeCoords: List<Pair<Double, Double>>?,
    day: Boolean,
    modifier: Modifier,
    zoom: Int,
    hazards: List<Pair<Double, Double>>,
) {
    var web by remember { mutableStateOf<WebView?>(null) }
    var ready by remember { mutableStateOf(false) }
    // Gösterge penceresi dinliyorsa: ilk karo + WebView'in o kareyi gerçekten çizmesi → "harita hazır".
    val frameReporter by androidx.compose.runtime.rememberUpdatedState(com.bivaydi.premium.core.ui.LocalMapFrameReporter.current)
    fun js(code: String) { web?.evaluateJavascript("window.bv && $code", null) }

    LaunchedEffect(ready, hazards) { if (ready) js("bv.setHazards && bv.setHazards(${hazardsJson(hazards)})") }

    LaunchedEffect(ready, day) { if (ready) js("bv.setDay($day)") }
    LaunchedEffect(ready, routeCoords) {
        if (!ready) return@LaunchedEffect
        val c = routeCoords
        if (c.isNullOrEmpty()) js("bv.setRouteLine([])")
        else {
            // Panel için seyreltilmiş geometri (WebView'e büyük dizi göndermemek için).
            val step = maxOf(1, c.size / 1500)
            val s = c.filterIndexed { i, _ -> i % step == 0 || i == c.lastIndex }
            js("bv.setRouteLine(" + s.joinToString(",", "[", "]") { "[${it.first},${it.second}]" } + ")")
        }
    }
    LaunchedEffect(ready, gps) {
        val g = gps ?: return@LaunchedEffect
        if (ready) js("bv.setPosition(${g.latitude}, ${g.longitude}, ${g.accuracyM}, true)")
    }
    DisposableEffect(Unit) {
        onDispose {
            frameReporter?.invoke(MAP_SOURCE_LEAFLET, false)
            web?.destroy(); web = null
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                setBackgroundColor(
                    if (com.bivaydi.premium.core.ui.VisualDebug.enabled) 0xFFFF0000.toInt()
                    else if (day) 0xFFF2F2F7.toInt() else 0xFF000000.toInt(),
                )
                addJavascriptInterface(
                    PanelBridge(
                        Handler(Looper.getMainLooper()),
                        onReady = {
                            ready = true
                            js("bv.setPanel($zoom)")
                        },
                        onTile = {
                            val view = web
                            if (view != null) {
                                view.postVisualStateCallback(1L, object : WebView.VisualStateCallback() {
                                    override fun onComplete(requestId: Long) { frameReporter?.invoke(MAP_SOURCE_LEAFLET, true) }
                                })
                            }
                        },
                    ),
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
                loadUrl(
                    "https://appassets.androidplatform.net/assets/map.html" +
                        if (com.bivaydi.premium.core.ui.VisualDebug.enabled) "?debug=1" else "",
                )
                web = this
            }
        },
    )
}
