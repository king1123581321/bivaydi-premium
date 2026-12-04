package com.bivaydi.premium

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.AdaptiveDiLinkScaffold
import com.bivaydi.premium.core.ui.DockItem
import com.bivaydi.premium.core.ui.ThemeConfig
import com.bivaydi.premium.core.vehicle.hud.HudInstruction
import com.bivaydi.premium.feature.launcher.CarPlayBridgeScreen
import com.bivaydi.premium.feature.launcher.ClusterDialScreen
import com.bivaydi.premium.feature.launcher.ClusterHudControlScreen
import com.bivaydi.premium.feature.launcher.ClusterLayout
import com.bivaydi.premium.feature.launcher.ClusterPresentationManager
import com.bivaydi.premium.feature.launcher.ClusterProjectionContent
import com.bivaydi.premium.feature.launcher.ClusterSizeProfile
import com.bivaydi.premium.feature.launcher.HomeScreen
import com.bivaydi.premium.feature.media.MediaScreen
import com.bivaydi.premium.feature.navigation.ArNavigationScreen
import com.bivaydi.premium.feature.navigation.ChargePlanner
import com.bivaydi.premium.feature.navigation.NavigationController
import com.bivaydi.premium.feature.navigation.SpeedLimitClient
import com.bivaydi.premium.feature.navigation.NavigationScreen
import com.bivaydi.premium.feature.navigation.RouteInbox
import com.bivaydi.premium.feature.sentry.SentryScreen
import com.bivaydi.premium.feature.telemetry.TelemetryScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val DOCK = listOf(
    DockItem("home", "Ana Ekran", Icons.Rounded.Home),
    DockItem("cluster", "Kadran", Icons.Rounded.Speed),
    DockItem("ar", "AR Sürüş", Icons.Rounded.Navigation),
    DockItem("navigation", "Harita", Icons.Rounded.Map),
    DockItem("telemetry", "Telemetri", Icons.Rounded.BatteryChargingFull),
    DockItem("sentry", "Nöbetçi", Icons.Rounded.Videocam),
    DockItem("media", "Medya", Icons.Rounded.PlayCircle),
    DockItem("bridge", "CarPlay", Icons.Rounded.CastConnected),
    DockItem("hud", "Gösterge", Icons.Rounded.Dashboard),
)

@Composable
fun BivaydiRoot(container: AppContainer, cluster: ClusterPresentationManager, themeConfig: ThemeConfig) {
    val context = LocalContext.current
    var selected by rememberSaveable { mutableStateOf("home") }
    val state by container.vehicle.state.collectAsStateWithLifecycle()
    val history by container.vehicle.history.collectAsStateWithLifecycle()
    val trip by container.vehicle.trip.collectAsStateWithLifecycle()
    val sentryArmed by container.sentry.armed.collectAsStateWithLifecycle()
    val sentryEvents by container.sentry.events.collectAsStateWithLifecycle()
    val preferHevc by container.settings.preferHevc.collectAsStateWithLifecycle()
    val hudBroadcast by container.settings.hudBroadcastEnabled.collectAsStateWithLifecycle()
    val pendingRoute by RouteInbox.pending.collectAsStateWithLifecycle()
    val nav = remember { NavigationController() }
    var networkLabel by remember { mutableStateOf("—") }
    var phoneUrls by remember { mutableStateOf<List<String>>(emptyList()) }
    val hevcAvailable = remember { container.dashcam.isHevcEncoderAvailable() }

    LaunchedEffect(pendingRoute) { if (pendingRoute != null) selected = "navigation" }

    val tabRequest by TabRequests.pending.collectAsStateWithLifecycle()
    LaunchedEffect(tabRequest) {
        tabRequest?.let { selected = it; TabRequests.pending.value = null }
    }

    // Rotada ilerleme + yeniden rota + hız uyarısı: hangi sekme açık olursa olsun çalışır.
    LaunchedEffect(state.gps) {
        val g = state.gps ?: return@LaunchedEffect
        if (nav.onGps(g)) nav.destination?.let { nav.requestRoute(g, it) }
        container.voice.speak(
            container.voice.announcer.speedWarning(state.displaySpeedKmh, nav.speedLimitKmh, System.currentTimeMillis()),
        )
    }

    // Sesli yönlendirme (uzak / yakın / şimdi bantları)
    LaunchedEffect(nav.liveInstruction, nav.stepIndex) {
        container.voice.onInstruction(nav.stepIndex, nav.liveInstruction)
    }

    // Yeni rota: anonsları sıfırla, menzil yeterli mi bir kez söyle (yalnızca doğrulanmış veriyle).
    val activeRoute = nav.route
    LaunchedEffect(activeRoute) {
        container.voice.announcer.reset()
        if (activeRoute == null) return@LaunchedEffect
        delay(4_000)
        val s = container.vehicle.state.value
        if (!s.isDemo) {
            ChargePlanner.advise(nav.remainingM / 1000.0, s.snapshot.rangeKm?.toDouble())
                ?.takeIf { it != ChargePlanner.Advice.OK }
                ?.let { container.voice.speak(container.voice.announcer.chargeWarning(it)) }
        }
    }

    // OSM hız sınırı (Overpass), hareket hâlinde ~20 sn'de bir.
    LaunchedEffect(Unit) {
        while (true) {
            val g = container.vehicle.state.value.gps
            if (g != null && g.speedKmh > 5f) {
                val limit = runCatching { withContext(Dispatchers.IO) { SpeedLimitClient.maxSpeedKmh(g.latitude, g.longitude) } }
                limit.onSuccess { nav.speedLimitKmh = it }
            }
            delay(20_000)
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            val r = withContext(Dispatchers.IO) { container.connectivity.snapshot() }
            networkLabel = r.activeTransport
            val port = container.routeServer.port
            phoneUrls = if (container.routeServer.running.value) {
                r.addresses.filter { it.iface.startsWith("wlan") || it.looksLikeHotspot || it.iface.startsWith("eth") }
                    .map { "http://${it.address}:$port" }
            } else emptyList()
            delay(15_000)
        }
    }

    // HUD yayını: yalnızca talimat anlamlı biçimde değişince gönder (≥10 m ya da manevra/sokak değişimi).
    var lastSent by remember { mutableStateOf<HudInstruction?>(null) }
    LaunchedEffect(nav.liveInstruction, hudBroadcast) {
        val ins = nav.liveInstruction ?: return@LaunchedEffect
        if (!hudBroadcast) return@LaunchedEffect
        val prev = lastSent
        val changed = prev == null || prev.maneuver != ins.maneuver || prev.street != ins.street ||
            kotlin.math.abs(prev.distanceMeters - ins.distanceMeters) >= 10
        if (changed) {
            container.hud.send(ins)
            lastSent = ins
        }
    }

    val projected: @Composable () -> Unit = {
        val s by container.vehicle.state.collectAsStateWithLifecycle()
        ClusterProjectionContent(s, nav.liveInstruction)
    }

    fun mirrorToCluster() {
        val layout = ClusterLayout.entries.getOrElse(container.settings.clusterLayout.value) { ClusterLayout.MAP }
        val profile = ClusterSizeProfile.entries.getOrElse(container.settings.clusterProfile.value) { ClusterSizeProfile.INCH_10_25 }
        val best = cluster.listDisplays(layout).firstOrNull()
        if (best != null) cluster.show(best.displayId, layout, profile, container.settings.projectionFps.value, projected)
        selected = "hud"
    }

    AdaptiveDiLinkScaffold(
        items = DOCK,
        selectedId = selected,
        onSelect = { selected = it },
        onHome = { selected = "home" },
        networkLabel = networkLabel,
        socPercent = state.snapshot.socPercent?.toInt(),
    ) { modifier ->
        val m = modifier.then(Modifier.fillMaxSize())
        when (selected) {
            "home" -> HomeScreen(state, themeConfig, sentryArmed, sentryEvents.size, onOpen = { selected = it }, modifier = m)
            "cluster" -> ClusterDialScreen(state, onMirrorToCluster = ::mirrorToCluster, modifier = m, instruction = nav.liveInstruction)
            "ar" -> ArNavigationScreen(
                state = state, controller = nav, dashcam = container.dashcam, cameras = container.cameras,
                voice = container.voice, onOpenMap = { selected = "navigation" }, modifier = m,
            )
            "navigation" -> NavigationScreen(
                state = state, controller = nav, phoneRouteUrls = phoneUrls,
                onInstruction = { /* nav.liveInstruction üzerinden izleniyor */ }, modifier = m,
            )
            "telemetry" -> TelemetryScreen(
                state, history, trip, container.vehicle.gpsSamples, container.settings,
                onResetTrip = container.vehicle::resetTrip, modifier = m,
            )
            "sentry" -> SentryScreen(
                state = state, sentry = container.sentry, cameras = container.cameras, dashcam = container.dashcam,
                decibel = container.decibel, preferHevc = preferHevc && hevcAvailable,
                onSimulateTurnSignal = { container.vehicle.mock.simulatedTurnSignal = it },
                onArmedChanged = { on ->
                    if (on) SentryForegroundService.start(context) else SentryForegroundService.stop(context)
                },
                modifier = m,
            )
            "media" -> MediaScreen(state, m)
            "bridge" -> CarPlayBridgeScreen(
                container.connectivity, container.mdns, container.settings, hevcAvailable,
                onMirrorToCluster = ::mirrorToCluster, modifier = m,
            )
            "hud" -> ClusterHudControlScreen(
                manager = cluster, settings = container.settings, hud = container.hud,
                liveInstruction = nav.liveInstruction, projectedContent = projected, modifier = m,
            )
        }
    }
}
