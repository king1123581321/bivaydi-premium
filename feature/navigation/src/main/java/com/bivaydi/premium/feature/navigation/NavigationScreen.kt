package com.bivaydi.premium.feature.navigation

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import com.bivaydi.premium.core.ui.Caption
import com.bivaydi.premium.core.ui.DiLinkColors
import com.bivaydi.premium.core.ui.GlassCard
import com.bivaydi.premium.core.vehicle.TelemetryCalculator
import com.bivaydi.premium.core.vehicle.hud.HudInstruction
import com.bivaydi.premium.core.vehicle.hud.Maneuver
import com.bivaydi.premium.core.vehicle.model.GpsSample
import com.bivaydi.premium.core.vehicle.model.VehicleState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Rota/istasyon durumu + rotada ilerleme. Uygulama kökünde tutulur ve kökte her GPS örneğiyle
 * [onGps] çağrılır; böylece harita, AR kamera, gösterge ve HUD hangi sekme açık olursa olsun
 * aynı canlı talimatı paylaşır.
 */
class NavigationController {
    var destination by mutableStateOf<RouteRequest?>(null)
    var route by mutableStateOf<RouteResult?>(null)
    var stepIndex by mutableIntStateOf(0)
    var stations by mutableStateOf<List<ChargingStation>>(emptyList())
    var follow by mutableStateOf(true)
    var status by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    var liveInstruction by mutableStateOf<HudInstruction?>(null)
    /** Sıradaki manevranın şeritleri (soldan sağa); yalnız manevraya ≤[LANES_SHOW_M] kala dolu. */
    var liveLanes by mutableStateOf<List<Lane>>(emptyList())
    var nearestIndex by mutableIntStateOf(0)
    var remainingM by mutableStateOf(0.0)
    var remainingS by mutableStateOf(0.0)
    var speedLimitKmh by mutableStateOf<Int?>(null)
    /** Gidiş yönünde 700 m içindeki hız kamerası (OSM), yoksa null. */
    var cameraAhead by mutableStateOf<CameraAhead?>(null)
    var arrived by mutableStateOf(false)
    internal var offRouteCount = 0

    /** Yeni hedef için rota istendiğinde (yeniden rotalama hariç) çağrılır; kök yerel rota geçmişine yazar. */
    var onRouteRequested: ((RouteRequest) -> Unit)? = null

    fun clear() {
        destination = null; route = null; stepIndex = 0; liveInstruction = null; liveLanes = emptyList(); status = null; offRouteCount = 0
        nearestIndex = 0; remainingM = 0.0; remainingS = 0.0; arrived = false
    }

    /** ETA (epoch ms) ya da rota yoksa null. */
    fun etaMs(nowMs: Long = System.currentTimeMillis()): Long? =
        if (route == null) null else nowMs + (remainingS * 1000).toLong()

    /** Test için değiştirilebilir rota sağlayıcı (varsayılan OSRM). */
    internal var router: (Double, Double, Double, Double) -> RouteResult? = OsrmClient::route

    // Rota isteği kendi kapsamında yaşar: sekme değişimi ya da yeni GPS örneği isteği iptal etmez.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var routeJob: Job? = null
    private var lastRequestMs = 0L

    /**
     * OSRM ile rota ister (eşzamansız). Aynı hedef için istek sürüyorsa yenisini açmaz.
     * Yeniden rotalamada eski rota ekranda kalır; başarısız olursa sessizce eskisiyle devam edilir.
     */
    fun requestRoute(from: GpsSample, req: RouteRequest, reroute: Boolean = false) {
        if (busy && destination == req) return
        // Rutin hedef tahmini için yerel geçmiş (yeniden rotalama sayılmaz; tekrarları kaydedici ayıklar).
        if (!reroute) runCatching { onRouteRequested?.invoke(req) }
        routeJob?.cancel()
        destination = req
        busy = true
        lastRequestMs = System.currentTimeMillis()
        val keepOld = reroute && route != null
        status = if (keepOld) "Yeniden rota hesaplanıyor…" else "Rota hesaplanıyor…"
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val r = withContext(Dispatchers.IO) { router(from.latitude, from.longitude, req.latitude, req.longitude) }
                if (r == null) status = if (keepOld) null else "Rota bulunamadı" else applyRoute(r)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = if (keepOld) null else "Rota alınamadı: ${e.message ?: "ağ hatası"}"
            } finally {
                if (routeJob === coroutineContext[Job]) busy = false
            }
        }
        routeJob = job
        job.start()
    }

    private fun applyRoute(r: RouteResult) {
        route = r
        stepIndex = if (r.steps.size > 1) 1 else 0
        nearestIndex = 0
        offRouteCount = 0
        arrived = false
        remainingM = r.distanceM
        remainingS = r.durationS
        status = null
    }

    /** Hedef var ama rota yoksa (GPS beklenirken seçildi / önceki istek başarısız) yeniden denemeli mi? */
    internal fun needsInitialRoute(nowMs: Long = System.currentTimeMillis()): Boolean =
        destination != null && route == null && !busy && !arrived && nowMs - lastRequestMs > RETRY_MS

    private companion object {
        const val RETRY_MS = 15_000L
        const val REROUTE_MIN_GAP_MS = 15_000L
        const val LANES_SHOW_M = 800.0
    }

    /**
     * Adımı ilerletir, kalan mesafe/süreyi ve canlı talimatı günceller.
     * @return yeniden rota gerekiyorsa true (4 ardışık örnek boyunca rotadan >80 m uzak).
     */
    fun onGps(g: GpsSample): Boolean {
        val r = route
        if (r == null || r.steps.isEmpty()) {
            liveInstruction = null
            liveLanes = emptyList()
            return needsInitialRoute()
        }
        var idx = stepIndex.coerceIn(0, r.steps.lastIndex)
        while (idx < r.steps.lastIndex && dist(g, r.steps[idx].latitude, r.steps[idx].longitude) < 30.0) idx++
        stepIndex = idx
        val step = r.steps[idx]
        val d = dist(g, step.latitude, step.longitude)
        liveInstruction = HudInstruction(step.maneuver, d.toInt(), step.street, step.roundaboutExit)
        val lanes = if (d <= LANES_SHOW_M) step.lanes else emptyList()
        if (lanes != liveLanes) liveLanes = lanes

        val near = RouteProgress.nearestIndex(r.coordinates, g.latitude, g.longitude, nearestIndex)
        nearestIndex = near
        remainingM = RouteProgress.remainingMeters(r.coordinates, near, g.latitude, g.longitude)
        remainingS = RouteProgress.remainingSeconds(r.distanceM, r.durationS, remainingM)

        if (step.maneuver == Maneuver.ARRIVE && d < 30.0) {
            arrived = true
            status = "Hedefe ulaşıldı"
            return false
        }
        val off = r.coordinates.getOrNull(near)?.let { dist(g, it.first, it.second) } ?: 0.0
        offRouteCount = if (off > 80.0) offRouteCount + 1 else 0
        if (offRouteCount >= 4 && !busy && destination != null &&
            System.currentTimeMillis() - lastRequestMs > REROUTE_MIN_GAP_MS
        ) {
            offRouteCount = 0
            return true
        }
        return false
    }
}

private class NavBridge(private val main: Handler) {
    var readyCb: () -> Unit = {}
    var tapCb: (Double, Double) -> Unit = { _, _ -> }
    var stationCb: (Int) -> Unit = {}
    var followCb: (Boolean) -> Unit = {}

    @JavascriptInterface fun onReady() { main.post { readyCb() } }
    @JavascriptInterface fun onMapTap(lat: Double, lon: Double) { main.post { tapCb(lat, lon) } }
    @JavascriptInterface fun onStationRoute(index: Int) { main.post { stationCb(index) } }
    @JavascriptInterface fun onFollowChanged(f: Boolean) { main.post { followCb(f) } }
}

private fun dist(g: GpsSample, lat: Double, lon: Double) = TelemetryCalculator.haversineMeters(g.latitude, g.longitude, lat, lon)

fun Maneuver.glyph(): String = when (this) {
    Maneuver.LEFT, Maneuver.SHARP_LEFT -> "←"
    Maneuver.RIGHT, Maneuver.SHARP_RIGHT -> "→"
    Maneuver.SLIGHT_LEFT -> "↖"
    Maneuver.SLIGHT_RIGHT -> "↗"
    Maneuver.UTURN -> "↶"
    Maneuver.ROUNDABOUT -> "⟳"
    Maneuver.ARRIVE -> "◉"
    Maneuver.STRAIGHT -> "↑"
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun NavigationScreen(
    state: VehicleState,
    controller: NavigationController,
    phoneRouteUrls: List<String>,
    onInstruction: (HudInstruction?) -> Unit,
    modifier: Modifier = Modifier,
    /** Bozuk yol hafızasındaki noktalar (yalnız yerel); haritada küçük turuncu noktalar. */
    hazards: List<Pair<Double, Double>> = emptyList(),
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val gmsMaps = remember { GoogleMapsHandoff.isAvailable(context) }
    val latest by rememberUpdatedState(state)
    val emit by rememberUpdatedState(onInstruction)
    val c = controller
    var webView by remember { mutableStateOf<WebView?>(null) }
    var ready by remember { mutableStateOf(false) }
    var pendingTap by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<GeocodeResult>>(emptyList()) }

    fun js(code: String) { webView?.evaluateJavascript("window.bv && $code", null) }

    fun pushRoute(r: RouteResult, d: RouteRequest) {
        val coords = r.coordinates.joinToString(",", "[", "]") { "[${it.first},${it.second}]" }
        js("bv.setRoute($coords, ${d.latitude}, ${d.longitude}, ${JSONObject.quote(d.name ?: "Hedef")})")
    }

    fun pushStations(list: List<ChargingStation>) {
        val g = latest.gps
        val arr = JSONArray()
        list.forEach { s ->
            val km = g?.let { "%.1f km".format(dist(it, s.latitude, s.longitude) / 1000) }
            val info = listOfNotNull(s.operator, s.sockets.joinToString().ifBlank { null }, s.capacity?.let { "$it nokta" }, km).joinToString(" · ")
            arr.put(JSONObject().put("lat", s.latitude).put("lon", s.longitude).put("name", s.name).put("info", info))
        }
        js("bv.setStations($arr)")
    }

    fun computeRoute(req: RouteRequest) {
        c.destination = req
        val from = latest.gps
        if (from == null) {
            c.status = "Rota için GPS konumu bekleniyor…"
            js("bv.setDestination(${req.latitude}, ${req.longitude}, ${JSONObject.quote(req.name ?: "Hedef")})")
            return
        }
        c.requestRoute(from, req)
    }

    val bridge = remember { NavBridge(Handler(Looper.getMainLooper())) }
    bridge.readyCb = {
        ready = true
        latest.gps?.let { js("bv.setPosition(${it.latitude}, ${it.longitude}, ${it.accuracyM}, ${c.follow})") }
        val r = c.route; val d = c.destination
        if (r != null && d != null) pushRoute(r, d) else if (d != null) js("bv.setDestination(${d.latitude}, ${d.longitude}, ${JSONObject.quote(d.name ?: "Hedef")})")
        if (c.stations.isNotEmpty()) pushStations(c.stations)
    }
    bridge.tapCb = { lat, lon -> pendingTap = lat to lon }
    bridge.stationCb = { i -> c.stations.getOrNull(i)?.let { computeRoute(RouteRequest(it.latitude, it.longitude, it.name)) } }
    bridge.followCb = { c.follow = it }

    // Telefondan / deep link ile gelen rota
    val pending by RouteInbox.pending.collectAsState()
    val hasGps = state.gps != null
    LaunchedEffect(pending, hasGps, ready) {
        val p = pending ?: return@LaunchedEffect
        if (!hasGps) {
            c.destination = p
            c.status = "Rota alındı (${p.name ?: "hedef"}), GPS bekleniyor…"
            return@LaunchedEffect
        }
        RouteInbox.consume()
        computeRoute(p)
    }

    // Rota değişince (ekrandan, telefondan ya da kökteki yeniden rotalamadan) haritaya çiz.
    val currentRoute = c.route
    LaunchedEffect(currentRoute, ready) {
        val r = currentRoute ?: return@LaunchedEffect
        val d = c.destination ?: return@LaunchedEffect
        if (ready) pushRoute(r, d)
    }

    // Konumu haritaya ilet. Adım ilerletme/yeniden rota uygulama kökünde (NavigationController.onGps).
    LaunchedEffect(state.gps, ready) {
        val g = state.gps ?: return@LaunchedEffect
        if (ready) js("bv.setPosition(${g.latitude}, ${g.longitude}, ${g.accuracyM}, ${c.follow})")
        emit(c.liveInstruction)
    }

    LaunchedEffect(hazards, ready) { if (ready) js("bv.setHazards && bv.setHazards(${hazardsJson(hazards)})") }

    DisposableEffect(Unit) { onDispose { webView?.destroy(); webView = null } }

    Box(modifier.clip(RoundedCornerShape(28.dp)).background(DiLinkColors.Background)) {
        // Ekranda en fazla 2 canlı harita (bölünmüş ekran): sınır doluysa harita yerine duran yer tutucu; arama/rota sürer.
        LiveMapGate(Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.userAgentString = settings.userAgentString + " bivaydi-premium/1.0"
                    setBackgroundColor(0xFF05070B.toInt())
                    addJavascriptInterface(bridge, "BivaydiBridge")
                    val loader = WebViewAssetLoader.Builder()
                        .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(ctx))
                        .build()
                    webViewClient = object : WebViewClientCompat() {
                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                            loader.shouldInterceptRequest(request.url)
                    }
                    // https origin → OSM karo sunucusu Referer başlığını alır (OSM karo politikası).
                    webChromeClient = object : android.webkit.WebChromeClient() {
                    override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                        android.util.Log.d("BivaydiWeb", "${m.messageLevel()} ${m.message()} @${m.lineNumber()}")
                        return true
                    }
                }
                loadUrl("https://appassets.androidplatform.net/assets/map.html")
                    webView = this
                }
            },
        )
        }

        // Üst sol: arama
        Column(Modifier.align(Alignment.TopStart).padding(12.dp).widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassCard(contentPadding = 8.dp) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    placeholder = { Text("Adres veya yer ara") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        val q = query.trim()
                        if (q.isNotEmpty()) scope.launch {
                            val g = latest.gps
                            results = runCatching {
                                withContext(Dispatchers.IO) { NominatimClient.search(q, g?.latitude, g?.longitude) }
                            }.getOrElse { c.status = "Arama hatası: ${it.message}"; emptyList() }
                            if (results.isEmpty() && c.status == null) c.status = "Sonuç yok"
                        }
                    }),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (results.isNotEmpty()) {
                    LazyColumn(Modifier.heightIn(max = 260.dp)) {
                        items(results) { r ->
                            Text(
                                r.name, maxLines = 2, color = DiLinkColors.TextPrimary, fontSize = 14.sp,
                                modifier = Modifier.fillMaxWidth().clickable {
                                    results = emptyList()
                                    computeRoute(RouteRequest(r.latitude, r.longitude, r.name.substringBefore(',')))
                                }.padding(vertical = 8.dp, horizontal = 4.dp),
                            )
                        }
                    }
                }
            }
            pendingTap?.let { (lat, lon) ->
                GlassCard(contentPadding = 10.dp) {
                    Caption("%.5f, %.5f".format(lat, lon))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { pendingTap = null; computeRoute(RouteRequest(lat, lon, "Seçilen nokta")) }) { Text("Buraya rota") }
                        FilledTonalButton(onClick = { pendingTap = null }) { Text("Vazgeç") }
                    }
                }
            }
        }

        // Üst sağ: eylemler
        Column(Modifier.align(Alignment.TopEnd).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.End) {
            FilledTonalButton(onClick = { c.follow = true; js("bv.setFollow(true)") }) { Text(if (c.follow) "Takip ●" else "Konumum") }
            FilledTonalButton(enabled = !c.busy, onClick = {
                val g = latest.gps
                if (g == null) { c.status = "Şarj istasyonu araması için GPS gerekli"; return@FilledTonalButton }
                c.busy = true; c.status = "Şarj istasyonları aranıyor (OSM)…"
                scope.launch {
                    runCatching { withContext(Dispatchers.IO) { OverpassClient.chargingStations(g.latitude, g.longitude, 15_000) } }
                        .onSuccess { list -> c.stations = list; c.status = "${list.size} şarj istasyonu bulundu"; pushStations(list) }
                        .onFailure { c.status = "Overpass hatası: ${it.message}" }
                    c.busy = false
                }
            }) { Text("Yakın şarj") }
            if (gmsMaps) {
                FilledTonalButton(onClick = { GoogleMapsHandoff.navigate(context, c.destination) }) { Text("Google Haritalar") }
            }
            if (c.route != null || c.destination != null) {
                FilledTonalButton(onClick = { c.clear(); js("bv.clearRoute()"); emit(null) }) { Text("Rotayı sil") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { js("bv.zoom(1)") }) { Text("+") }
                FilledTonalButton(onClick = { js("bv.zoom(-1)") }) { Text("−") }
            }
        }

        // Alt: rota özeti / durum / telefondan rota adresi
        Column(Modifier.align(Alignment.BottomStart).padding(12.dp).widthIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            c.liveInstruction?.let { ins ->
                GlassCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(ins.maneuver.glyph() + (ins.roundaboutExit?.let { " $it" } ?: ""), fontSize = 40.sp, color = DiLinkColors.Green)
                        Column {
                            Text(
                                if (ins.distanceMeters >= 1000) "%.1f km".format(ins.distanceMeters / 1000f) else "${ins.distanceMeters} m",
                                fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = DiLinkColors.TextPrimary,
                            )
                            Text(ins.street.ifBlank { "—" }, color = DiLinkColors.TextSecondary, maxLines = 1)
                        }
                    }
                    c.route?.let {
                        val eta = c.etaMs()?.let { ms -> java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(ms)) } ?: "—"
                        Caption("Kalan %.1f km · %d dk · varış %s".format(c.remainingM / 1000, (c.remainingS / 60).toInt(), eta))
                    }
                }
            }
            c.status?.let { GlassCard(contentPadding = 10.dp) { Caption(it, color = DiLinkColors.TextPrimary) } }
            if (phoneRouteUrls.isNotEmpty()) {
                GlassCard(contentPadding = 10.dp) {
                    Caption("Telefondan rota gönder (aynı Wi-Fi/hotspot):")
                    phoneRouteUrls.forEach { Text(it, color = DiLinkColors.Blue, fontSize = 14.sp) }
                }
            }
        }
    }
}
