package com.bivaydi.premium

import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.floatingDockReserve
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.ui.appleMaterial
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.foundation.layout.offset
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
import com.bivaydi.premium.feature.launcher.ClusterSizeProfile
import com.bivaydi.premium.feature.launcher.ClusterDesign
import com.bivaydi.premium.feature.launcher.ClusterDesignView
import com.bivaydi.premium.feature.launcher.DriveMode
import com.bivaydi.premium.feature.launcher.HomeData
import com.bivaydi.premium.feature.launcher.HomeHost
import com.bivaydi.premium.feature.launcher.LauncherStyle
import com.bivaydi.premium.feature.launcher.LayoutEditorDialog
import com.bivaydi.premium.feature.launcher.MapSlot
import com.bivaydi.premium.feature.launcher.NavSummary
import com.bivaydi.premium.feature.launcher.cockpit.COCKPIT_TOGGLE_ID
import com.bivaydi.premium.feature.launcher.cockpit.CockpitHome
import com.bivaydi.premium.feature.launcher.cockpit.CockpitHomeState
import com.bivaydi.premium.feature.launcher.cockpit.CockpitNetwork
import com.bivaydi.premium.feature.media.NowPlayingStrip
import android.content.res.Configuration
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.platform.LocalConfiguration
import com.bivaydi.premium.core.ui.appleSpring
import com.bivaydi.premium.feature.launcher.WeatherNow
import com.bivaydi.premium.feature.launcher.resolveDriveMode
import com.bivaydi.premium.feature.launcher.ShowResult
import com.bivaydi.premium.feature.navigation.MapPanel
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.paletteFor
import com.bivaydi.premium.core.ui.rememberHour
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.foundation.layout.fillMaxWidth
import com.bivaydi.premium.core.ui.SubPage
import com.bivaydi.premium.feature.media.NowPlayingCard
import com.bivaydi.premium.feature.media.NowPlayingPanel
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.ui.unit.dp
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

/** Dock / ana ekran / `--es tab apps` kimliği: Uygulama Arşivi'ni açar, seçili sekmeyi değiştirmez. */
private const val APPS_ID = "apps"

/** Dock: 5 temel sekme + Uygulamalar (+ ayrı Ana Ekran düğmesi). İkincil sayfalar alt sayfa olarak açılır. */
private val DOCK = listOf(
    DockItem("cluster", "Kadran", Icons.Rounded.Speed),
    DockItem("ar", "AR Nav", Icons.Rounded.Navigation),
    DockItem("carplay", "CarPlay", Icons.Rounded.CastConnected),
    DockItem("media", "Medya", Icons.Rounded.PlayCircle),
    DockItem("iptv", "TV", Icons.Rounded.LiveTv),
    DockItem("vehicle", "Araç", Icons.Rounded.DirectionsCar),
    // Telefon (Favoriler · Son aramalar · Tuş takımı) ve Rehber: aynı ekran, farklı açılış sekmesi (bkz. phone/).
    DockItem("phone", "Telefon", Icons.Rounded.Call),
    DockItem("contacts", "Rehber", Icons.Rounded.Contacts),
    // Sekme değil: Uygulama Arşivi katmanını açar (bkz. APPS_ID).
    DockItem("apps", "Uygulamalar", Icons.Rounded.Apps),
)


/** Alt sayfa → üst sekme (dock vurgusu ve geri düğmesi için). */
private val SUBPAGE_PARENT = mapOf(
    "navigation" to "ar",
    "bridge" to "carplay",
    "telemetry" to "vehicle",
    "sentry" to "vehicle",
    "hud" to "vehicle",
    "extras" to "vehicle",
    "devchat" to "vehicle",
    "memory" to "vehicle",
    "automations" to "vehicle",
    "comfort" to "vehicle",
    "scene" to "ar",
)
private val SUBPAGE_TITLE = mapOf(
    "navigation" to "Harita",
    "bridge" to "Bağlantı ve tanılama",
    "telemetry" to "Sürüş ve enerji",
    "sentry" to "Nöbetçi",
    "hud" to "Gösterge ve HUD",
    "extras" to "Modlar ve akıllı özellikler",
    "devchat" to "Geliştirici",
    "memory" to "Bellek ve Depolama",
    "automations" to "Otomasyonlar",
    "comfort" to "Araç kontrolleri",
    "scene" to "Sürüş sahnesi",
    "weather" to "Hava",
)
/** Üst ortada kendi seçicisi/çubuğu olan sekmeler: çoklu görev noktaları burada gösterilmez. */
private val TOP_BAR_TABS = setOf("iptv", "media", "browser")
private val PARENT_TITLE = mapOf("ar" to "AR Nav", "carplay" to "CarPlay", "vehicle" to "Araç")

@Composable
fun BivaydiRoot(container: AppContainer, cluster: ClusterPresentationManager, themeConfig: ThemeConfig) {
    val context = LocalContext.current
    // Etkin içerik. Bölünmüş ekranda `selected` ODAKLI bölmenin içeriğidir (bkz. SplitController): dock, sekme
    // istekleri, rota kutusu, Geliştiriciye Yaz… hepsi odaklı bölmeyi değiştirir; Ana ekran istenirse bölünmüş ekran kapanır.
    val singleTab = rememberSaveable { mutableStateOf("home") }
    val split = com.bivaydi.premium.split.rememberSplitController(
        singleTab,
        initial = { com.bivaydi.premium.split.SplitConfig.decode(container.settings.splitConfig.value) },
        persist = { container.settings.setSplitConfig(it.encode()) },
    )
    var selected by split
    var appLibrary by rememberSaveable { mutableStateOf(false) }
    val state by container.vehicle.state.collectAsStateWithLifecycle()
    val history by container.vehicle.history.collectAsStateWithLifecycle()
    val trip by container.vehicle.trip.collectAsStateWithLifecycle()
    val personalRangeKm by container.vehicle.personalRangeKm.collectAsStateWithLifecycle()
    val sentryArmed by container.sentry.armed.collectAsStateWithLifecycle()
    val sentryEvents by container.sentry.events.collectAsStateWithLifecycle()
    val preferHevc by container.settings.preferHevc.collectAsStateWithLifecycle()
    val hudBroadcast by container.settings.hudBroadcastEnabled.collectAsStateWithLifecycle()
    val pendingRoute by RouteInbox.pending.collectAsStateWithLifecycle()
    val nav = remember { NavigationController() }
    // Aşama 6 ekstraları (modlar, sesli komut, yorgunluk, bozuk yol, rutin hedef, mesaj okuma, HA) — uygulama içi.
    val extras = remember { com.bivaydi.premium.extras.ExtrasController(context, container, nav) }
    extras.openTab = { selected = it }
    var networkLabel by remember { mutableStateOf("—") }
    var connReport by remember { mutableStateOf<com.bivaydi.premium.core.vehicle.net.ConnectivityReport?>(null) }
    var phoneUrls by remember { mutableStateOf<List<String>>(emptyList()) }
    val hevcAvailable = remember { container.dashcam.isHevcEncoderAvailable() }

    // ---- Tasarım (Apple dili) ----
    val st = container.settings
    val appearance by st.appearance.collectAsStateWithLifecycle()
    val clusterDesignIdx by st.clusterDesign.collectAsStateWithLifecycle()
    val ringsCenterMap by st.ringsCenterMap.collectAsStateWithLifecycle()
    val layoutPark by st.layoutPark.collectAsStateWithLifecycle()
    val layoutDrive by st.layoutDrive.collectAsStateWithLifecycle()
    val layoutCharge by st.layoutCharge.collectAsStateWithLifecycle()
    val paint by st.carPaint.collectAsStateWithLifecycle()
    val yieldToCarPlay by st.yieldClusterToCarPlay.collectAsStateWithLifecycle()
    val elecPrice by st.electricityPrice.collectAsStateWithLifecycle()
    val fuelPrice by st.fuelPrice.collectAsStateWithLifecycle()
    val iceL100 by st.iceConsumption.collectAsStateWithLifecycle()
    val assistLane by st.assistLaneWarning.collectAsStateWithLifecycle()
    val assistHeadway by st.assistHeadwayWarning.collectAsStateWithLifecycle()
    val assistCollision by st.assistCollisionWarning.collectAsStateWithLifecycle()
    val assistLeadDeparted by st.assistLeadDeparted.collectAsStateWithLifecycle()
    val homeCockpit by st.homeCockpit.collectAsStateWithLifecycle()
    // Klasik dock: yatayda Sol / Sağ / Üst / Alt, dikeyde Üst / Alt (Kokpit etkilenmez). Dock dışındaki üst katmanlar
    // (TV mini oynatıcı, Uygulama Arşivi açılış noktası, ses baloncuğu) dock'un kenarına göre konumlanır.
    val dockPosIdx by st.dockPosition.collectAsStateWithLifecycle()
    val dockPos = com.bivaydi.premium.core.ui.DockPosition.fromIndex(dockPosIdx)
    val dockEdge = com.bivaydi.premium.core.ui.DockPosition.effective(
        dockPos, LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE,
    )
    val dockMetrics = com.bivaydi.premium.core.ui.CarLayoutMetrics.fromHeight(LocalConfiguration.current.screenHeightDp.dp)
    val dockReserve = dockMetrics.floatingDockReserve
    val climatePkg by st.climatePackage.collectAsStateWithLifecycle()
    val comfortOn by st.comfortControls.collectAsStateWithLifecycle()
    val comfortDiag by container.comfort.diagnostics.collectAsStateWithLifecycle()
    val hour = rememberHour()
    // "Tema duvar kâğıdını izlesin" (varsayılan açık): vurgu, kart/cam tonu, kontrast seçili duvar kâğıdından; anlam renkleri sabit.
    val palette = com.bivaydi.premium.core.ui.rememberThemedPalette(paletteFor(appearance, hour))
    val clusterDesign = ClusterDesign.entries.getOrElse(clusterDesignIdx) { ClusterDesign.RINGS }
    val clusterShowDesignUi by container.settings.clusterShowDesign.collectAsStateWithLifecycle()
    val clusterFollowWallpaperUi by container.settings.clusterFollowWallpaper.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }
    // DiPlay canlı CarPlay haritası akıyor mu (ana ekran medya alanındaki telefon kartının durum satırı).
    val diplayStreaming by com.bivaydi.premium.feature.navigation.DiPlayStream.active.collectAsStateWithLifecycle()
    var weather by remember { mutableStateOf<WeatherNow?>(null) }

    // IPTV: tek oynatıcı; "Mini" ya da sekmeden çıkınca yüzen mini oynatıcı önceki sekmenin üstünde sürer.
    val iptvMode by container.iptv.mode.collectAsStateWithLifecycle()
    var lastNonIptvTab by rememberSaveable { mutableStateOf("home") }
    LaunchedEffect(selected) { if (selected != "iptv") lastNonIptvTab = selected }
    val iptvToMini: () -> Unit = {
        // Bölünmüş ekranda TV bir bölmedeyse "Mini": o bölme kapanır, oynatma öbür içeriğin üstünde mini oynatıcıda sürer.
        val tvPane = if (split.active) split.session.paneOf("iptv") else null
        if (tvPane != null) split.close(tvPane) else selected = lastNonIptvTab.takeIf { it != "iptv" } ?: "home"
    }

    // CarPlay yönlendirmesi (bildirimden, ikincil kaynak): yalnız kendi rotamız yokken kullanılır.
    // Dinleyici bildirim kaybolunca / 3 sn'lik yeniden okumada bulamayınca temizler; HUD döngüsü ayrıca 10 sn tazeliğe bakar.
    val carPlayGuidance by com.bivaydi.premium.core.vehicle.nav.CarPlayGuidanceHub.guidance.collectAsStateWithLifecycle()
    val carPlayVoice by st.carPlayVoice.collectAsStateWithLifecycle()
    val ownRouteActive = nav.route != null || nav.destination != null
    val carPlayNav = carPlayGuidance?.takeIf { !ownRouteActive }
    val navSummary = if (carPlayNav != null) {
        NavSummary(
            instruction = carPlayNav.toHudInstruction(),
            remainingKm = carPlayNav.remainingKm,
            remainingMin = carPlayNav.remainingMin,
            eta = carPlayNav.eta,
            speedLimit = nav.speedLimitKmh,
            cameraAheadM = nav.cameraAhead?.distanceM,
            source = NavSummary.SOURCE_CARPLAY,
            sourceText = carPlayNav.instruction ?: carPlayNav.street,
        )
    } else NavSummary(
        instruction = nav.liveInstruction,
        remainingKm = if (nav.route != null) nav.remainingM / 1000.0 else null,
        remainingMin = if (nav.route != null) (nav.remainingS / 60).toInt() else null,
        eta = nav.etaMs()?.let { java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(it)) },
        speedLimit = nav.speedLimitKmh,
        cameraAheadM = nav.cameraAhead?.distanceM,
        // Gösterge "ardından" kartı: sıradaki adımdan sonraki manevra; mesafe = sıradaki adımın OSRM uzunluğu.
        then = nav.liveInstruction?.let {
            val steps = nav.route?.steps.orEmpty()
            val cur = steps.getOrNull(nav.stepIndex)
            steps.getOrNull(nav.stepIndex + 1)?.let { n ->
                com.bivaydi.premium.core.vehicle.hud.HudInstruction(n.maneuver, (cur?.distanceM ?: 0.0).toInt(), n.street, n.roundaboutExit)
            }
        },
    )
    val mapSlot: MapSlot = { mod, day ->
        val s by container.vehicle.state.collectAsStateWithLifecycle()
        // CarPlay bağlı ve DiPlay canlı haritayı paylaşıyorsa (gösterge + ana ekran) CarPlay haritası ve rotası,
        // değilse kendi haritamız. DiPlay her görünüm için ayrı çözücü açar; ekranda aynı anda en fazla 2 harita olur.
        com.bivaydi.premium.feature.navigation.DiPlayLiveMap(mod) { m -> MapPanel(s.gps, nav.route?.coordinates, day, m, hazards = extras.mapHazards) }
    }
    // Ana ekran harita alanı (Stüdyo/Widget/Klasik/Izgara/Kokpit): Ayarlar → "Ana ekran haritası" (bivaydi / DiPlay /
    // Otomatik). DiPlay canlıyken dokunma DiPlay'i tam ekran açar; ana ekranda tek alan canlı DiPlay tutar (diğeri kart).
    val homeMapSourceRaw by st.homeMapSource.collectAsStateWithLifecycle()
    val homeMapSource = com.bivaydi.premium.feature.navigation.HomeMapSource.parse(homeMapSourceRaw)
    val homeMapSlot: MapSlot = { mod, day ->
        val s by container.vehicle.state.collectAsStateWithLifecycle()
        com.bivaydi.premium.feature.navigation.HomeMap(
            source = homeMapSource, modifier = mod,
            ownMap = { m -> MapPanel(s.gps, nav.route?.coordinates, day, m, hazards = extras.mapHazards) },
            card = { m, reason -> com.bivaydi.premium.mapsource.DiPlayMapCard(palette, reason, m) { container.settings.setHomeMapSource("auto") } },
        )
    }
    // Kokpit'in sağ harita alanı: manevraya yaklaşınca küçük canlı AR kamera görünümüne geçer (tek kamera sahibi:
    // paylaşılan dashcam yalnız boştayken açılır). Kör nokta radarı uyarırken kamera kör nokta balonuna bırakılır.
    val cockpitMapSlot: MapSlot = { mod, day ->
        val s by container.vehicle.state.collectAsStateWithLifecycle()
        com.bivaydi.premium.feature.navigation.ArCockpitMapSlot(
            state = s, controller = nav, dashcam = container.dashcam, cameras = container.cameras,
            yieldCamera = s.snapshot.blindSpotLeft == true || s.snapshot.blindSpotRight == true,
            modifier = mod,
        ) { m -> homeMapSlot(m, day) }
    }

    // "bivaydi Gösterge" (ayrı görevli ClusterCastActivity, OverDrive yansıtma): güncel rota özeti + harita yuvası.
    val castToken = remember { Any() }
    androidx.compose.runtime.SideEffect { com.bivaydi.premium.feature.launcher.ClusterCastBridge.publish(castToken, navSummary, mapSlot) }
    androidx.compose.runtime.DisposableEffect(castToken) {
        onDispose { com.bivaydi.premium.feature.launcher.ClusterCastBridge.clear(castToken) }
    }

    // Hava durumu (Open-Meteo tahmin + hava kalitesi): tek kaynak WeatherRepository (30 dk önbellek, çevrimdışında son
    // veri). Konum yoksa son konum / İstanbul. Döngü 5 dk'da bir bakar; ağa yalnız önbellek eskiyince ya da 5 km yer değişince çıkar.
    val wxReport by com.bivaydi.premium.feature.launcher.weather.WeatherRepository.report.collectAsStateWithLifecycle()
    LaunchedEffect(wxReport) { wxReport?.let { weather = it.toNow() } }
    LaunchedEffect(Unit) {
        val repo = com.bivaydi.premium.feature.launcher.weather.WeatherRepository  // init + ağ IO'da (refresh)
        while (true) {
            val g = container.vehicle.state.value.gps
            val r = runCatching { repo.refresh(context, g?.latitude, g?.longitude) }.getOrNull()
            delay(com.bivaydi.premium.core.vehicle.perf.RuntimePace.scaled(if (r == null) 60_000L else 5 * 60_000L, maxFactor = 3))
        }
    }
    // Otomasyonların "dış sıcaklık" sinyali (hava durumundan; yoksa koşul sağlanmaz).
    LaunchedEffect(weather) { container.automation.outsideTempC = weather?.tempC?.toDouble() }

    LaunchedEffect(pendingRoute) { if (pendingRoute != null) selected = "navigation" }

    // Sürüş sahnesi: vites D'de otomatik aç (ayar, varsayılan KAPALI; yalnız gerçek vites verisiyle),
    // P/R/N'de önceki ekrana dön. Yalnız ekran değişir; araca komut yok.
    val sceneAutoD by st.driveSceneAutoD.collectAsStateWithLifecycle()
    var sceneReturnTab by remember { mutableStateOf<String?>(null) }
    var sceneLastGear by remember { mutableStateOf<com.bivaydi.premium.core.vehicle.model.Gear?>(null) }
    LaunchedEffect(state.snapshot.gear, state.isDemo, sceneAutoD) {
        val g = state.snapshot.gear
        when (com.bivaydi.premium.feature.navigation.assist.DriveSceneAutoSwitch.decide(sceneAutoD, !state.isDemo, sceneLastGear, g, selected == "scene")) {
            com.bivaydi.premium.feature.navigation.assist.DriveSceneAutoSwitch.Action.OPEN -> { sceneReturnTab = selected; selected = "scene" }
            com.bivaydi.premium.feature.navigation.assist.DriveSceneAutoSwitch.Action.CLOSE -> { selected = sceneReturnTab ?: "home"; sceneReturnTab = null }
            com.bivaydi.premium.feature.navigation.assist.DriveSceneAutoSwitch.Action.NONE -> Unit
        }
        if (g != com.bivaydi.premium.core.vehicle.model.Gear.UNKNOWN) sceneLastGear = g
    }

    // Uzaktan Tanılama: etkin sekme ve gösterge durumu status.json'a yazılır (yalnız okuma).
    LaunchedEffect(selected) { com.bivaydi.premium.carlink.CarLinkUiBus.activeTab.value = selected }

    // Geliştiriciye Yaz: açmadan önce o anki ekranın görüntüsü (yerelde, kaldırılabilir ek) alınır.
    val devChatUnread by container.devChat.unread.collectAsStateWithLifecycle()
    val chatScope = rememberCoroutineScope()
    var openingChat by remember { mutableStateOf(false) }
    fun openDevChat() {
        if (selected == "devchat" || openingChat) return
        openingChat = true
        val from = selected
        chatScope.launch {
            try { container.devChat.prepareFrom(from) } finally { openingChat = false; selected = "devchat" }
        }
    }
    // Yanıtlar manevraya yakınken (≤400 m) sesli okunmaz.
    LaunchedEffect(Unit) {
        container.devChat.maneuverSoon = { (nav.liveInstruction?.distanceMeters ?: Int.MAX_VALUE) <= 400 }
    }

    // Bölünmüş ekran isteği (kısayol / ekran görüntüsü testleri): --es split ar,iptv --ef split_ratio 0.6
    val splitRequest by com.bivaydi.premium.split.SplitRequests.pending.collectAsStateWithLifecycle()
    val landscapeNow = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    LaunchedEffect(splitRequest) {
        splitRequest?.let { req ->
            split.applyRequest(req, landscapeNow) { container.tv.routeTab(it) }
            com.bivaydi.premium.split.SplitRequests.pending.value = null
        }
    }

    val tabRequest by TabRequests.pending.collectAsStateWithLifecycle()
    LaunchedEffect(tabRequest) {
        tabRequest?.let {
            when (it) {
                APPS_ID -> appLibrary = true
                // "wallpaper": ana ekran + düzenleyici (Duvar kâğıdı seçicisi) — kısayol ve ekran görüntüsü testleri için
                "wallpaper" -> { selected = "home"; editing = true }
                else -> selected = container.tv.routeTab(it)
            }
            TabRequests.pending.value = null
        }
    }

    // Rotada ilerleme + yeniden rota + hız uyarısı: hangi sekme açık olursa olsun çalışır.
    LaunchedEffect(state.gps) {
        val g = state.gps ?: return@LaunchedEffect
        if (nav.onGps(g)) nav.destination?.let { nav.requestRoute(g, it, reroute = nav.route != null) }
        container.voice.speak(
            container.voice.announcer.speedWarning(state.displaySpeedKmh, nav.speedLimitKmh, System.currentTimeMillis()),
        )
    }

    // Sesli yönlendirme (uzak / yakın / şimdi bantları)
    LaunchedEffect(nav.liveInstruction, nav.stepIndex) {
        container.voice.onInstruction(nav.stepIndex, nav.liveInstruction, nav.liveLanes)
    }
    // CarPlay talimatı (isteğe bağlı, varsayılan kapalı: CarPlay kendi sesiyle de okur). Adım kimliği kendi rotamızla çakışmaz.
    LaunchedEffect(carPlayNav, carPlayVoice) {
        if (!carPlayVoice) return@LaunchedEffect
        val ins = carPlayNav?.toHudInstruction() ?: return@LaunchedEffect
        container.voice.onInstruction(com.bivaydi.premium.core.vehicle.nav.CarPlayGuidanceHub.stepKey, ins)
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

    // OSM hız kameraları: çevredeki liste ~5 km yarıçapta önbelleklenir, araç 2,5 km uzaklaşınca yenilenir;
    // her saniye gidiş yönündeki en yakın kamera hesaplanır ve bir kez sesli uyarılır.
    LaunchedEffect(Unit) {
        var cams: List<com.bivaydi.premium.feature.navigation.SpeedCamera> = emptyList()
        var fetchedAt: Pair<Double, Double>? = null
        var lastFetchMs = 0L
        while (true) {
            val g = container.vehicle.state.value.gps
            if (g != null) {
                val moved = fetchedAt?.let { com.bivaydi.premium.core.vehicle.TelemetryCalculator.haversineMeters(it.first, it.second, g.latitude, g.longitude) }
                val now = System.currentTimeMillis()
                if ((moved == null || moved > com.bivaydi.premium.feature.navigation.SpeedCameraWatch.REFRESH_MOVE_M) && now - lastFetchMs > 30_000) {
                    lastFetchMs = now
                    runCatching { withContext(Dispatchers.IO) { com.bivaydi.premium.feature.navigation.SpeedCameraClient.fetch(g.latitude, g.longitude) } }
                        .onSuccess { cams = it; fetchedAt = g.latitude to g.longitude }
                }
                val ahead = com.bivaydi.premium.feature.navigation.SpeedCameraWatch.ahead(cams, g.latitude, g.longitude, g.bearing, g.speedKmh)
                nav.cameraAhead = ahead
                ahead?.let { a -> container.voice.announcer.cameraWarning(a)?.let { container.voice.speak(it) } }
            } else {
                nav.cameraAhead = null
            }
            delay(1_000)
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
            connReport = r
            val port = container.routeServer.port
            phoneUrls = if (container.routeServer.running.value) {
                r.addresses.filter { it.iface.startsWith("wlan") || it.looksLikeHotspot || it.iface.startsWith("eth") }
                    .map { "http://${it.address}:$port" }
            } else emptyList()
            delay(15_000)
        }
    }

    // HUD yayını (deneysel, varsayılan kapalı): her saniye güncel talimat; aynı paket saniyede bir canlı tutulur,
    // rota yoksa / kapatılınca HUD temizlenir. Önceki oturumdan kalan HUD açılışta temizlenir.
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { container.hud.clear(force = true) } }
    LaunchedEffect(hudBroadcast) {
        if (!hudBroadcast) {
            com.bivaydi.premium.core.vehicle.hud.HudLinkStatus.publish(com.bivaydi.premium.core.vehicle.hud.HudLinkState.Off)
            withContext(Dispatchers.IO) { container.hud.clear(force = true) }; return@LaunchedEffect
        }
        while (true) {
            // Kendi rotamız öncelikli; yoksa taze (<10 sn) CarPlay talimatı. Aynı izinli HUD paketleri (ok/mesafe/sokak).
            val own = nav.liveInstruction?.takeIf { !nav.arrived }
            val carPlay = if (nav.route == null && nav.destination == null) {
                com.bivaydi.premium.core.vehicle.nav.CarPlayGuidanceHub
                    .fresh(android.os.SystemClock.elapsedRealtime())?.toHudInstruction()
            } else null
            val ins = own ?: carPlay
            // Ayarlardaki durum satırı: kapalı / rota yok / gönderiliyor / alıcı yok (yalnız bilgi; yeni paket yok).
            val link = withContext(Dispatchers.IO) {
                val installed = container.hud.isReceiverInstalled()
                val result = if (ins != null) container.hud.send(ins) else { container.hud.clear(); null }
                com.bivaydi.premium.core.vehicle.hud.HudLinkStatus.from(true, installed, ins != null, result)
            }
            com.bivaydi.premium.core.vehicle.hud.HudLinkStatus.publish(link)
            delay(1_000)
        }
    }

    val projected: @Composable () -> Unit = {
        val s by container.vehicle.state.collectAsStateWithLifecycle()
        val h = rememberHour()
        // Aracın göstergesi (BYD harita penceresi): hız/batarya BYD'de zaten var → yalnız harita + yönlendirme.
        val showDesign by container.settings.clusterShowDesign.collectAsStateWithLifecycle()
        // "Kadran temayı izlesin": ton, vurgu, kart/cam rengi seçili temadan (yalnız arayüz; araca komut yok).
        // Tema değişimi göstergede de 1200 ms'lik yumuşak renk geçişiyle.
        val followWp by container.settings.clusterFollowWallpaper.collectAsStateWithLifecycle()
        val basePalette = paletteFor(appearance, h)
        val wallpaper = com.bivaydi.premium.core.ui.rememberWallpaper(basePalette)
        val clusterPalette = com.bivaydi.premium.core.ui.animatePalette(
            com.bivaydi.premium.core.ui.ClusterTheme.palette(basePalette, wallpaper, followWp),
        )
        if (showDesign) {
            if (com.bivaydi.premium.core.ui.LocalOnCluster.current) {
                LaunchedEffect(Unit) {
                    com.bivaydi.premium.feature.launcher.ClusterDiagnostics.content(
                        com.bivaydi.premium.feature.launcher.ClusterContentMode.DESIGN, mapReady = false,
                    )
                }
            }
            // Seçili kadran tasarımı (1920×720 tuvali göstergeye ölçeklenir). Kadran katmanı yuvası: Atölye tasarımlarındaki
            // "scene" öğesine sürüş sahnesi takılır (ayar açıksa; hız tasarımda olduğu için sahne kendi hızını çizmez).
            val sceneOnCluster by container.settings.driveSceneOnCluster.collectAsStateWithLifecycle()
            val sceneSlot: @Composable (Modifier, Boolean) -> Unit = remember {
                { m, night ->
                    val ss by container.vehicle.state.collectAsStateWithLifecycle()
                    com.bivaydi.premium.feature.navigation.assist.DriveSceneClusterLayer(ss, weather?.code, container.settings, night, m, showSpeed = false)
                }
            }
            val layers = remember(sceneOnCluster) {
                com.bivaydi.premium.feature.launcher.ClusterLayerSlots(scene = sceneSlot.takeIf { sceneOnCluster })
            }
            androidx.compose.runtime.CompositionLocalProvider(com.bivaydi.premium.feature.launcher.LocalClusterLayers provides layers) {
                com.bivaydi.premium.feature.launcher.ClusterDesignView(
                    clusterDesign, clusterPalette, s, navSummary, paint, ringsCenterMap, mapSlot, Modifier.fillMaxSize(),
                )
            }
        } else {
            // Harita 3 sn'de kare üretmezse pencere kendi vektör yedeğini çizer (asla boş kalmaz).
            // Harita araçla döner (ayar); CarPlay haritası akarken yön verilmez (iPhone zaten yönlendirir).
            com.bivaydi.premium.feature.launcher.BydClusterWindow(
                clusterPalette, navSummary, mapSlot, Modifier.fillMaxSize(), speedKmh = s.displaySpeedKmh,
                headingDeg = s.gps?.takeIf { it.hasBearing && !diplayStreaming }?.bearing,
            )
        }
        // Sinyal kamerası: kadranın üstünde sol/sağ kenarda yuvarlak pencere (yalnız gerçek göstergede; görüntü, komut yok).
        if (com.bivaydi.premium.core.ui.LocalOnCluster.current) {
            com.bivaydi.premium.feature.launcher.SignalCameraClusterLayer(s, container.settings, container.dashcam)
        }
    }

    fun handClusterToCarPlay() {
        cluster.dismiss()
        DiPlayBridge.launch(context)
    }

    // CarPlay (kablolu iPhone + DiPlay) algılanınca göstergeyi DiPlay'e bırak.
    LaunchedEffect(yieldToCarPlay) {
        if (!yieldToCarPlay) return@LaunchedEffect
        var wasConnected = false
        while (true) {
            val connected = DiPlayBridge.isInstalled(context) && DiPlayBridge.iPhoneOnUsb(context)
            if (connected && !wasConnected) cluster.dismiss()
            wasConnected = connected
            delay(5_000)
        }
    }

    // Göstergeye otomatik bağlan: DiLink 5'te paylaşımlı gösterge ekranı ("shared_…_0") ancak direksiyon
    // menüsünden "Full/Small screen navi" seçilince ortaya çıkar. 3 sn'de bir bakılır; ekran belirince bağlanılır,
    // kaybolunca bırakılır. CarPlay (DiPlay) göstergeyi aldıysa dokunulmaz. Başarısız denemeler 30 sn'de bir tekrarlanır.
    var clusterStatus by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    LaunchedEffect(yieldToCarPlay) {
        var lastFailMs = 0L
        var base: Pair<Boolean, String>? = null
        while (true) {
            val layout = ClusterLayout.entries.getOrElse(container.settings.clusterLayout.value) { ClusterLayout.MAP }
            val profile = ClusterSizeProfile.entries.getOrElse(container.settings.clusterProfile.value) { ClusterSizeProfile.INCH_10_25 }
            val all = runCatching { cluster.listDisplays(layout) }.getOrDefault(emptyList())
            val best = all.firstOrNull { it.rank <= 3 }
            // Gerçekten görünen pencere: Presentation ekran boyutu değişince (BYD tam ↔ küçük navi) kendini kapatır;
            // bayat "bağlı" durumu burada temizlenir ve aşağıda yeniden bağlanılır.
            val activeId = cluster.liveDisplayId()
            val carPlayHasIt = yieldToCarPlay && DiPlayBridge.isInstalled(context) && DiPlayBridge.iPhoneOnUsb(context)
            val now = System.currentTimeMillis()
            base = when {
                carPlayHasIt -> true to "Gösterge şu an CarPlay'de (DiPlay)"
                // Yansıtma etkinliği göstergede; Presentation o ekrana açılmaz (yönetici ekranı listelemez).
                best == null && com.bivaydi.premium.feature.launcher.ClusterCastState.occupiedDisplayId != null ->
                    true to "Gösterge 'bivaydi Gösterge' ile yansıtılıyor (OverDrive) · Ekran #" +
                        com.bivaydi.premium.feature.launcher.ClusterCastState.occupiedDisplayId
                best == null -> {
                    if (activeId != null && all.none { it.displayId == activeId }) cluster.dismiss()
                    false to ("Gösterge ekranı görünmüyor. Direksiyondaki gösterge menüsünden navigasyonu " +
                        "\"Full screen navi\" ya da \"Small screen navi\" yapın; ekran belirince otomatik bağlanır." +
                        if (all.isNotEmpty()) " (Görülen ekranlar: ${all.joinToString { "#${it.displayId} ${it.name} ${it.width}×${it.height}" + if (it.isOn) "" else " kapalı" }})" else "")
                }
                activeId == best.displayId -> true to "Göstergeye bağlı · ${best.name}"
                now - lastFailMs < 30_000 -> base ?: (false to "Göstergeye bağlanılamadı")
                else -> when (val r = cluster.show(best.displayId, layout, profile, container.settings.projectionFps.value, projected)) {
                    is ShowResult.Failed -> { lastFailMs = now; false to "Göstergeye bağlanılamadı: ${r.message}" }
                    else -> true to "Göstergeye bağlı · ${best.name}"
                }
            }
            // Tanı: ekran kimliği/adı/boyutu, yerleşim, içerik kipi, harita hazır mı (ayarlar + CarLink durumu).
            val diagLine = com.bivaydi.premium.feature.launcher.ClusterDiagnostics.line(
                com.bivaydi.premium.feature.launcher.ClusterDiagnostics.state.value,
            )
            clusterStatus = base?.let { (ok, text) -> ok to (if (diagLine.isNotBlank()) "$text\n$diagLine" else text) }
            com.bivaydi.premium.carlink.CarLinkUiBus.clusterStatus.value = clusterStatus?.second
            delay(3_000)
        }
    }

    fun mirrorToCluster() {
        val layout = ClusterLayout.entries.getOrElse(container.settings.clusterLayout.value) { ClusterLayout.MAP }
        val profile = ClusterSizeProfile.entries.getOrElse(container.settings.clusterProfile.value) { ClusterSizeProfile.INCH_10_25 }
        val best = cluster.listDisplays(layout).firstOrNull()
        if (best != null) cluster.show(best.displayId, layout, profile, container.settings.projectionFps.value, projected)
        selected = "hud"
    }

    if (editing) {
        // Tuş stili seçicisi diyalogda da canlı: seçim diyalogdaki tuşlara anında yansır.
        com.bivaydi.premium.core.ui.ProvideButtonStyle(palette = palette) {
            LayoutEditorDialog(
                p = palette, layouts = listOf(layoutPark, layoutDrive, layoutCharge), appearance = appearance, paintArgb = paint,
                onLayout = st::setLayout, onAppearance = st::setAppearance, onPaint = st::setCarPaint, onDismiss = { editing = false },
                dockPosition = dockPosIdx, onDockPosition = st::setDockPosition,
                clusterDesign = clusterDesign, clusterFollowTheme = clusterFollowWallpaperUi,
                onClusterDesign = { st.setClusterDesign(it.ordinal); container.settings.setClusterShowDesign(true) },
            )
        }
    }

    // Ana ekran düzeni (Park / Sürüş / Şarj) ve Kokpit: hızlı geçiş açıksa ya da o durumun düzeni Kokpit ise,
    // yatay ekranda ana sekme tam ekran Kokpit olur (kendi alt dock'u ile). Dikeyde klasik düzen kalır.
    val homeMode = resolveDriveMode(state)
    val homeStyleIdx = when (homeMode) { DriveMode.PARK -> layoutPark; DriveMode.DRIVE -> layoutDrive; DriveMode.CHARGE -> layoutCharge }
    val homeStyle = LauncherStyle.entries.getOrElse(homeStyleIdx) { LauncherStyle.STUDIO }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val cockpitOn = selected == "home" && landscape && (homeCockpit || homeStyle == LauncherStyle.COCKPIT)
    // Uygulama Arşivi web kutucukları (uygulama kurulu değilse): YouTube / YT Music → Medya web sekmesi, Chrome → tarayıcı.
    val openInternal: (String) -> Unit = { target ->
        appLibrary = false
        when (target) {
            com.bivaydi.premium.feature.launcher.applibrary.WebApps.YOUTUBE -> {
                com.bivaydi.premium.feature.media.web.MediaWeb.request(com.bivaydi.premium.feature.media.web.MediaWeb.YOUTUBE); selected = "media"
            }
            com.bivaydi.premium.feature.launcher.applibrary.WebApps.YOUTUBE_MUSIC -> {
                com.bivaydi.premium.feature.media.web.MediaWeb.request(com.bivaydi.premium.feature.media.web.MediaWeb.MUSIC); selected = "media"
            }
            com.bivaydi.premium.feature.launcher.applibrary.MusicTile.TARGET -> {
                com.bivaydi.premium.feature.media.web.MediaWeb.request(com.bivaydi.premium.feature.media.web.MediaWeb.MUSIC_APP); selected = "media"
            }
            com.bivaydi.premium.feature.launcher.applibrary.PhoneTiles.PHONE -> selected = "phone"
            com.bivaydi.premium.feature.launcher.applibrary.PhoneTiles.CONTACTS -> selected = "contacts"
            else -> { com.bivaydi.premium.feature.media.web.BrowserRequests.open(); selected = "browser" }
        }
    }
    // Başka ekrandan tarayıcı isteği (ör. Film & Dizi'deki resmî platform kutucukları) → tarayıcı sekmesine geç.
    val browserPending by com.bivaydi.premium.feature.media.web.BrowserRequests.pending.collectAsStateWithLifecycle()
    LaunchedEffect(browserPending) { if (browserPending != null && selected != "browser") selected = "browser" }
    // İçerik "Tam ekran" (Medya web / tarayıcı): dock, araç çubuğu ve üst noktalar çekilir. Ekran değişince kapanır.
    val contentFull by com.bivaydi.premium.core.ui.ContentFullScreen.active.collectAsStateWithLifecycle()
    val webFull = contentFull && !split.active && (selected == "media" || selected == "browser")
    LaunchedEffect(selected, split.active) { com.bivaydi.premium.core.ui.ContentFullScreen.set(false) }
    // Kokpit içerik yuvaları (sol kart / sağ büyük alan): yuvaya basılı tut → seçici. Kalıcı: AppSettings.
    val cockpitLeftRaw by container.settings.cockpitLeftSlot.collectAsStateWithLifecycle()
    val cockpitRightRaw by container.settings.cockpitRightSlot.collectAsStateWithLifecycle()
    val cockpitLeft = remember(cockpitLeftRaw) {
        com.bivaydi.premium.feature.launcher.cockpit.CockpitSlot.parse(cockpitLeftRaw, com.bivaydi.premium.feature.launcher.cockpit.CockpitSlotPosition.LEFT)
    }
    val cockpitRight = remember(cockpitRightRaw) {
        com.bivaydi.premium.feature.launcher.cockpit.CockpitSlot.parse(cockpitRightRaw, com.bivaydi.premium.feature.launcher.cockpit.CockpitSlotPosition.RIGHT)
    }
    // Kokpit yuvası TV'yi gösteriyorsa yüzen mini oynatıcı / tam ekran TV katmanı çizilmez (paylaşılan tek oynatıcı yüzeyi).
    val tvInCockpitSlot = cockpitOn && (
        cockpitLeft.kind == com.bivaydi.premium.feature.launcher.cockpit.CockpitSlot.Kind.IPTV ||
            cockpitRight.kind == com.bivaydi.premium.feature.launcher.cockpit.CockpitSlot.Kind.IPTV
        )
    // Kökten sağlanan yuva içerikleri (harita, sürüş görünümü ve uygulama kartı Kokpit'in kendisinde çizilir).
    val cockpitSlotContent: @Composable (com.bivaydi.premium.feature.launcher.cockpit.CockpitSlot, Modifier) -> Unit = { slot, mod ->
        when (slot.kind) {
            com.bivaydi.premium.feature.launcher.cockpit.CockpitSlot.Kind.DIPLAY ->
                // DiPlay gömülü canlı CarPlay haritası (EMBED_MAP); yoksa / akmıyorsa / harita alanı DiPlay'i tutuyorsa kart.
                com.bivaydi.premium.feature.navigation.HomeMap(
                    source = com.bivaydi.premium.feature.navigation.HomeMapSource.DIPLAY, modifier = mod,
                    ownMap = { m -> com.bivaydi.premium.feature.launcher.cockpit.CockpitDiPlayCard(palette, m) },
                    card = { m, reason -> com.bivaydi.premium.mapsource.DiPlayMapCard(palette, reason, m) { container.settings.setHomeMapSource("auto") } },
                )
            com.bivaydi.premium.feature.launcher.cockpit.CockpitSlot.Kind.IPTV ->
                com.bivaydi.premium.feature.media.tv.TvSlotView(container.tv, state, onOpenTv = { selected = "iptv" }, modifier = mod)
            com.bivaydi.premium.feature.launcher.cockpit.CockpitSlot.Kind.BROWSER ->
                com.bivaydi.premium.feature.media.web.WebSlotView(state, onOpenBrowser = { selected = "browser" }, modifier = mod)
            com.bivaydi.premium.feature.launcher.cockpit.CockpitSlot.Kind.MEDIA ->
                NowPlayingPanel(mod, onOpenMedia = {
                    com.bivaydi.premium.feature.media.web.MediaWeb.request(com.bivaydi.premium.feature.media.web.MediaWeb.NOW); selected = "media"
                })
            com.bivaydi.premium.feature.launcher.cockpit.CockpitSlot.Kind.SCENE ->
                com.bivaydi.premium.feature.navigation.assist.DriveSceneScreen(state, weather?.code, container.settings, palette.dark, mod)
            com.bivaydi.premium.feature.launcher.cockpit.CockpitSlot.Kind.CAMERA ->
                com.bivaydi.premium.feature.navigation.CockpitCameraSlot(
                    dashcam = container.dashcam, cameras = container.cameras,
                    yieldCamera = state.snapshot.blindSpotLeft == true || state.snapshot.blindSpotRight == true,
                    onOpenCamera = { selected = "ar" }, modifier = mod,
                )
            // Harita / Sürüş durumu / uygulama kartı Kokpit'in kendisinde çizilir.
            else -> Unit
        }
    }
    // Dock'taki hızlı bellek temizliği: dokun → temizle (boşalan bayt), uzun bas → Bellek ekranı.
    val appCtx = context.applicationContext
    val quickClean: suspend () -> Long? = { com.bivaydi.premium.memory.MemoryCleaner.get(appCtx).quickClean() }
    val openMemory: () -> Unit = { appLibrary = false; selected = "memory" }
    val homeOpen: (String) -> Unit = { id ->
        if (id == APPS_ID) appLibrary = true
        if (id == COCKPIT_TOGGLE_ID) st.setHomeCockpit(true)
        if (id != COCKPIT_TOGGLE_ID && id != APPS_ID) selected = id
    }

    com.bivaydi.premium.extras.ExtrasRuntime(extras, state, palette, classic = !cockpitOn)
    // Oto Yıkama / Mola: yalnız tam ekran mod ekranı (altındaki kameralar/harita çizilmez; nav/HUD döngüleri sürer).
    if (com.bivaydi.premium.extras.rememberFullScreenMode(container)) {
        com.bivaydi.premium.extras.ExtrasModeScreen(extras, state, palette)
        // Tam ekran modda da bağlantı açıkken çip görünür kalır (dokunma ekranı değiştirmez).
        com.bivaydi.premium.carlink.CarLinkChip(container.carLink) { }
        return
    }

    // Sekme / alt sayfa içeriği: tek ekranda tam alan, bölünmüş ekranda her bölmede (kimlik, bölme içi gezinme, değiştirici).
    // Bölme içinden açılan sayfalar [go] ile o bölmede açılır; tek ekranda `selected`'ı değiştirir (eski davranış).
    val tabContent: @Composable (String, (String) -> Unit, Modifier) -> Unit = { id, go, outer ->
        val parent = SUBPAGE_PARENT[id]
        val subPage: @Composable (@Composable (Modifier) -> Unit) -> Unit = { body ->
            SubPage(
                title = SUBPAGE_TITLE[id] ?: "",
                onBack = { go(parent ?: "home") },
                backLabel = PARENT_TITLE[parent] ?: "Geri",
                modifier = outer,
            ) { body(Modifier.fillMaxWidth().weight(1f)) }
        }
        val m = outer
        // Vale açıkken ayarlar, yolculuk geçmişi, Nöbetçi olayları PIN ister (yalnız bu uygulamada).
        if (com.bivaydi.premium.extras.valetLocks(container, id)) {
            subPage { sm -> com.bivaydi.premium.extras.ValetLockedScreen(container, sm) }
        } else when (id) {
            "carplay" -> CarPlayHomeScreen(
                state = state, nav = navSummary, mapSlot = mapSlot, onOpen = go,
                onHandClusterToCarPlay = ::handClusterToCarPlay, modifier = m,
            )
            "vehicle" -> VehicleHubScreen(
                state = state, paintArgb = paint, sentryArmed = sentryArmed, sentryEvents = sentryEvents.size,
                tripKm = trip.distanceKm, onOpen = { if (it == "devchat") openDevChat() else go(it) },
                onEditHome = { editing = true }, modifier = m,
                personalRangeKm = personalRangeKm, devChatUnread = devChatUnread,
            )
            "home" -> {
                val mode = homeMode
                val trusted = !state.isDemo && trip.energyKwh > 0.0
                val cost = if (trusted) trip.energyKwh * elecPrice else null
                val savings = cost?.let { trip.distanceKm * iceL100 / 100.0 * fuelPrice - it }
                val homeData = HomeData(
                    state, navSummary, trip.distanceKm, cost, savings, sentryArmed, sentryEvents.size, weather, paint,
                    personalRangeKm = personalRangeKm,
                )
                val openNowPlaying = {
                    com.bivaydi.premium.feature.media.web.MediaWeb.request(com.bivaydi.premium.feature.media.web.MediaWeb.NOW); go("media")
                }
                // Widget düzeni (feature:launcher/widgets): kendi şeridi, ızgarası ve alt çubuğu; ayarları AppSettings'te JSON.
                if (homeStyle == LauncherStyle.WIDGETS) com.bivaydi.premium.feature.launcher.widgets.WidgetHome(
                    data = homeData, mode = mode, palette = palette, settings = container.settings, mapSlot = homeMapSlot,
                    onOpen = { id -> if (id == "surround") com.bivaydi.premium.surround.SurroundViewActivity.start(context) else homeOpen(id) },
                    onEditHome = { editing = true }, modifier = m,
                    mediaPanel = { mod -> NowPlayingPanel(mod, onOpenMedia = openNowPlaying) },
                    mediaStrip = { mod -> NowPlayingStrip(mod, onOpenMedia = openNowPlaying) },
                    avgKwhPerKm = remember(trip) { container.vehicle.consumption.avgKwhPerKm() },
                    dashcam = container.dashcam.state,
                    networkLabel = networkLabel,
                ) else HomeHost(
                    data = homeData,
                    style = homeStyle,
                    mode = mode, palette = palette, mapSlot = homeMapSlot,
                    onOpen = homeOpen, onEdit = { editing = true }, modifier = m,
                    mediaSlot = { mod ->
                        NowPlayingPanel(mod, onOpenMedia = {
                            com.bivaydi.premium.feature.media.web.MediaWeb.request(com.bivaydi.premium.feature.media.web.MediaWeb.NOW); go("media")
                        })
                    },
                    projectionStreaming = diplayStreaming,
                )
            }
            "cluster" -> ClusterDialScreen(
                p = palette, state = state, nav = navSummary, paintArgb = paint, design = clusterDesign,
                appearance = appearance, centerMap = ringsCenterMap, yieldToCarPlay = yieldToCarPlay, mapSlot = mapSlot,
                onDesign = { st.setClusterDesign(it.ordinal); container.settings.setClusterShowDesign(true) }, onAppearance = st::setAppearance,
                showDesignOnCar = clusterShowDesignUi, onShowDesignOnCar = container.settings::setClusterShowDesign,
                onCenterMap = st::setRingsCenterMap, onYieldToCarPlay = st::setYieldClusterToCarPlay,
                onMirror = ::mirrorToCluster, onHandToCarPlay = ::handClusterToCarPlay,
                clusterStatus = clusterStatus, modifier = m,
                followWallpaper = clusterFollowWallpaperUi, onFollowWallpaper = st::setClusterFollowWallpaper,
                clusterPalette = run {
                    val rawBase = paletteFor(appearance, hour)
                    com.bivaydi.premium.core.ui.ClusterTheme.palette(
                        rawBase, com.bivaydi.premium.core.ui.rememberWallpaper(rawBase), clusterFollowWallpaperUi,
                    )
                },
                onTestPattern = {
                    com.bivaydi.premium.feature.launcher.startClusterTestPattern(
                        cluster,
                        ClusterLayout.entries.getOrElse(st.clusterLayout.value) { ClusterLayout.MAP },
                        ClusterSizeProfile.entries.getOrElse(st.clusterProfile.value) { ClusterSizeProfile.INCH_10_25 },
                        st.projectionFps.value, projected,
                    )
                },
            )
            "ar" -> ArNavigationScreen(
                state = state, controller = nav, dashcam = container.dashcam, cameras = container.cameras,
                voice = container.voice, onOpenMap = { go("navigation") }, modifier = m,
                assistLane = assistLane, assistHeadway = assistHeadway,
                assistCollision = assistCollision, assistLeadDeparted = assistLeadDeparted,
            )
            "navigation" -> subPage { sm ->
                NavigationScreen(
                    state = state, controller = nav, phoneRouteUrls = phoneUrls,
                    hazards = extras.mapHazards,
                    onInstruction = { /* nav.liveInstruction üzerinden izleniyor */ }, modifier = sm,
                )
            }
            "telemetry" -> subPage { sm ->
                TelemetryScreen(
                    state, history, trip, container.vehicle.gpsSamples, container.settings,
                    onResetTrip = container.vehicle::resetTrip, modifier = sm,
                    tripComputer = container.tripComputer, personalRangeKm = personalRangeKm,
                    avgKwhPerKm = remember(trip) { container.vehicle.consumption.avgKwhPerKm() },
                )
            }
            "sentry" -> subPage { sm -> SentryScreen(
                state = state, sentry = container.sentry, cameras = container.cameras, dashcam = container.dashcam,
                decibel = container.decibel, preferHevc = preferHevc && hevcAvailable,
                onSimulateTurnSignal = { container.vehicle.mock.simulatedTurnSignal = it },
                onArmedChanged = { on ->
                    if (on) SentryForegroundService.start(context) else SentryForegroundService.stop(context)
                },
                modifier = sm,
                coordinator = container.dashcamCoordinator,
            ) }
            // Şimdi Çalınıyor kahramanı MediaScreen'in içinde (sürüşte kilit paneline taşınır).
            "media" -> MediaScreen(state, m)
            // Telefon / Rehber: aynı ekran (Bluetooth rehberi sistem sağlayıcısındaysa; yoksa aracın telefon uygulaması kartı).
            "phone", "contacts" -> com.bivaydi.premium.phone.PhoneScreen(
                state,
                if (id == "contacts") com.bivaydi.premium.phone.PhoneTab.CONTACTS else com.bivaydi.premium.phone.PhoneTab.FAVORITES,
                m,
            )
            // Uygulama içi tarayıcı (Chrome kurulu değilse arşivdeki "Google Chrome" kutucuğu).
            "browser" -> com.bivaydi.premium.feature.media.web.WebBrowserScreen(state, m)
            // IPTV Orta (bölünmüş) görünüm; Tam ekran aşağıda dock'un da üstünde ayrı katman olarak çizilir.
            // TV merkezi: Canlı TV (Orta görünüm) · Film & Dizi; tam ekran katmanlar aşağıda TvOverlays'te.
            "iptv" -> com.bivaydi.premium.feature.media.tv.TvHubScreen(container.tv, state, onMini = iptvToMini, modifier = m)
            "extras" -> subPage { sm -> com.bivaydi.premium.extras.ExtrasSettingsScreen(extras, state, sm) }
            "automations" -> subPage { sm -> com.bivaydi.premium.automation.AutomationsScreen(container.automation, sm) }
            // Araç konfor kontrolleri (deneysel): ana anahtar kapalıysa yalnız Ayarlar'a yönlendirme kartı.
            "comfort" -> subPage { sm ->
                com.bivaydi.premium.comfort.VehicleControlsScreen(container, state, onOpenSettings = { selected = "extras" }, modifier = sm)
            }
            // Hava (widget'lara dokununca / otomasyon "open_screen weather"): salt okunur.
            "weather" -> subPage { sm ->
                val unitsRaw by container.settings.units.collectAsStateWithLifecycle()
                val wxUnits = remember(unitsRaw) { com.bivaydi.premium.core.vehicle.settings.UnitPrefs.decode(unitsRaw) }
                com.bivaydi.premium.feature.launcher.weather.WeatherScreen(
                    units = wxUnits,
                    gps = state.gps?.let { it.latitude to it.longitude },
                    driving = state.displaySpeedKmh >= 5f,
                    modifier = sm,
                )
            }
            "memory" -> subPage { sm -> com.bivaydi.premium.memory.MemoryHubScreen(container.settings, sm) }
            "scene" -> subPage { sm ->
                com.bivaydi.premium.feature.navigation.assist.DriveSceneScreen(state, weather?.code, container.settings, palette.dark, sm)
            }
            "bridge" -> subPage { sm ->
                CarPlayBridgeScreen(
                    container.connectivity, container.mdns, container.settings, hevcAvailable,
                    onMirrorToCluster = ::mirrorToCluster, modifier = sm,
                    vehicle = container.vehicle,
                    topSection = {
                        val valet by container.modes.valet.collectAsStateWithLifecycle()
                        com.bivaydi.premium.carlink.CarLinkSection(container.carLink, valet)
                        com.bivaydi.premium.feature.media.adb.AdbConnectionSection()
                    },
                )
            }
            "devchat" -> subPage { sm ->
                val valet by container.modes.valet.collectAsStateWithLifecycle()
                com.bivaydi.premium.carlink.DevChatScreen(container.devChat, container.carLink, valet, sm)
            }
            "hud" -> subPage { sm ->
                ClusterHudControlScreen(
                    manager = cluster, settings = container.settings, hud = container.hud,
                    liveInstruction = nav.liveInstruction, projectedContent = projected,
                    state = state, nav = navSummary, modifier = sm,
                    cameras = container.cameras,
                )
            }
            // Bilinmeyen kimlik (eski kısayol): boş bölme yerine hiçbir şey çizilmez (eski davranış).
            else -> Unit
        }
    }

    // Bölme seçicisi: yalnız bölmeye konabilen içerikler. Simge kutucuğu renkleri yalnız ApplePalette'ten.
    val tvTab by container.tv.tab.collectAsStateWithLifecycle()
    val splitCatalog = remember(palette, tvTab) {
        val options = listOf(
            com.bivaydi.premium.core.ui.SplitPickerOption("cluster", "Kadran", Icons.Rounded.Speed, palette.indigo),
            com.bivaydi.premium.core.ui.SplitPickerOption("ar", "AR Nav", Icons.Rounded.Navigation, palette.blue),
            com.bivaydi.premium.core.ui.SplitPickerOption("navigation", "Harita", Icons.Rounded.Map, palette.teal),
            com.bivaydi.premium.core.ui.SplitPickerOption("scene", "Sürüş sahnesi", Icons.Rounded.Navigation, palette.indigo),
            com.bivaydi.premium.core.ui.SplitPickerOption("carplay", "CarPlay", Icons.Rounded.CastConnected, palette.green),
            com.bivaydi.premium.core.ui.SplitPickerOption("media", "Medya", Icons.Rounded.PlayCircle, palette.pink),
            com.bivaydi.premium.core.ui.SplitPickerOption("live", "Canlı TV", Icons.Rounded.LiveTv, palette.indigo),
            com.bivaydi.premium.core.ui.SplitPickerOption("vod", "Film & Dizi", Icons.Rounded.Movie, palette.pink),
            com.bivaydi.premium.core.ui.SplitPickerOption("vehicle", "Araç", Icons.Rounded.DirectionsCar, palette.blue),
            com.bivaydi.premium.core.ui.SplitPickerOption("sentry", "Nöbetçi", Icons.Rounded.Shield, palette.red),
            com.bivaydi.premium.core.ui.SplitPickerOption("telemetry", "Sürüş ve enerji", Icons.Rounded.BatteryChargingFull, palette.green),
            com.bivaydi.premium.core.ui.SplitPickerOption("memory", "Bellek", Icons.Rounded.Memory, palette.gray),
            com.bivaydi.premium.core.ui.SplitPickerOption("devchat", "Geliştirici", Icons.Rounded.ChatBubble, palette.teal),
        )
        val highlight: (String) -> String = { id ->
            if (id == com.bivaydi.premium.feature.media.tv.TvHub.TAB_ID) {
                if (tvTab == com.bivaydi.premium.feature.media.tv.TvTab.VOD) "vod" else "live"
            } else id
        }
        com.bivaydi.premium.split.SplitCatalog(
            options = options,
            resolve = { container.tv.routeTab(it) },
            highlight = highlight,
            title = { id -> options.firstOrNull { it.id == highlight(id) }?.title ?: SUBPAGE_TITLE[id] ?: id },
            icon = { id -> options.firstOrNull { it.id == highlight(id) }?.icon ?: Icons.Rounded.Apps },
            tint = { id -> options.firstOrNull { it.id == highlight(id) }?.tint ?: palette.gray },
        )
    }

    // Palet + tuş stili (8 stil, Ana ekranı düzenle → Tuş stili). Sürüşte Aurora kenarı durur (dikkat dağıtmaz).
    // Araç kontrol çubuğu "Geri": önce açık katmanların kendi geri işleyicileri (Uygulama Arşivi, TV, web…), sonra üst sayfa.
    val backDispatcher = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    com.bivaydi.premium.core.ui.ProvideButtonStyle(palette = palette, reduceMotion = homeMode == DriveMode.DRIVE) {
    // Dikey yığın: üstte tüm uygulama (dock'lar, Kokpit, katmanlar), en altta tam genişlikte araç kontrol çubuğu.
    Column(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxWidth().weight(1f)) {
    Crossfade(targetState = cockpitOn, animationSpec = appleSpring(), label = "homeCockpit") { cockpit ->
    if (cockpit) {
        Box(Modifier.fillMaxSize()) {
            val avgKwhPerKm = remember(trip) { container.vehicle.consumption.avgKwhPerKm() }
            CockpitHome(
                state = CockpitHomeState.from(
                    state, navSummary, routeActive = ownRouteActive || carPlayNav != null, trip = trip,
                    avgKwhPerKm = avgKwhPerKm, personalRangeKm = personalRangeKm, sentryArmed = sentryArmed,
                    network = CockpitNetwork(networkLabel, connReport?.wifiEnabled, connReport?.bluetoothEnabled),
                    weatherTempC = weather?.tempC,
                ),
                palette = palette, paintArgb = paint, mapSlot = cockpitMapSlot,
                onOpen = homeOpen,
                onCancelRoute = { nav.clear() },
                onClassic = {
                    st.setHomeCockpit(false)
                    // Bu durumun düzeni Kokpit seçiliyse klasik karşılığı Bölünmüş olur (yoksa geçiş takılı kalırdı).
                    if (homeStyle == LauncherStyle.COCKPIT) st.setLayout(homeMode.ordinal, LauncherStyle.SPLIT.ordinal)
                },
                climatePackage = climatePkg,
                // Konfor açık ve klima yazılabilirse Kokpit "Klima" düğmesi bivaydi'nin Araç kontrolleri sayfasını açar.
                onClimate = if (comfortOn && comfortDiag.writable(com.bivaydi.premium.core.vehicle.control.ComfortFeature.CLIMATE_TEMP)) {
                    { selected = "comfort" }
                } else null,
                mediaSlot = { mod ->
                    NowPlayingStrip(mod, onOpenMedia = {
                        com.bivaydi.premium.feature.media.web.MediaWeb.request(com.bivaydi.premium.feature.media.web.MediaWeb.NOW); selected = "media"
                    })
                },
                voiceSlot = {
                    com.bivaydi.premium.extras.VoiceDockButton(extras, com.bivaydi.premium.feature.navigation.voice.VoiceBubblePlacement.Above)
                },
                carCardExtra = { com.bivaydi.premium.extras.CockpitCarCardModes(extras, state) },
                suggestion = extras.suggestion?.let { extras.suggestionUi(it).first },
                onSuggestion = { extras.suggestion?.let { sg -> extras.startSuggestedRoute(sg, extras.suggestionUi(sg).second) } },
                hazardChip = extras.hazardAhead?.let { extras.hazardChipText(it) },
                cleanSlot = {
                    com.bivaydi.premium.core.ui.QuickCleanButton(
                        onClean = quickClean, onLongPress = openMemory,
                        role = com.bivaydi.premium.core.ui.ButtonRole.Secondary,
                        corner = com.bivaydi.premium.core.ui.LocalCarMetrics.current.innerCorner,
                    )
                },
                onOpenInternal = openInternal,
                leftSlot = cockpitLeft,
                rightSlot = cockpitRight,
                onSlotsChange = { l, r ->
                    container.settings.setCockpitLeftSlot(l.encode())
                    container.settings.setCockpitRightSlot(r.encode())
                },
                slotContent = { slot, _, mod -> cockpitSlotContent(slot, mod) },
            )
            UpdateBanner(container.updater)
            com.bivaydi.premium.carlink.DevChatBanner(container.devChat) { openDevChat() }
            com.bivaydi.premium.carlink.CarLinkChip(container.carLink, devChatUnread, { openDevChat() }) { selected = "bridge" }
            LocksOffBadge(container.settings, androidx.compose.ui.Alignment.TopCenter)
            com.bivaydi.premium.automation.AutomationBannerHost(container.automation)
            com.bivaydi.premium.feature.launcher.BlindSpotCameraOverlay(state, container.settings, container.cameras, container.dashcam)
            // Nöbetçi uyarısı (Dashcam + Nöbetçi koordinatörü): üst ortada cam kart; "Olayı aç" → Nöbetçi › Olaylar.
            androidx.compose.foundation.layout.Box(
                androidx.compose.ui.Modifier.fillMaxSize().padding(top = 20.dp),
                contentAlignment = androidx.compose.ui.Alignment.TopCenter,
            ) {
                com.bivaydi.premium.feature.sentry.SentryAlertBanner(container.dashcamCoordinator, onOpen = {
                    com.bivaydi.premium.feature.sentry.SentryTabRequest.pending.value = 1
                    selected = "sentry"
                })
            }
        }
    } else
    AdaptiveDiLinkScaffold(
        items = DOCK,
        selectedId = SUBPAGE_PARENT[selected] ?: selected,
        onSelect = { if (it == APPS_ID) appLibrary = true else selected = it },
        onHome = { selected = "home" },
        // Dock'ta uzun basma → "Yan yana aç": o içerik bölünmüş ekranın yeni bölmesinde açılır.
        onLongSelect = { id -> if (com.bivaydi.premium.split.SplitRouting.canPane(id)) split.open(with = id) },
        // "Uygulamalar"ın hemen ardındaki boşluk: hızlı bellek temizliği.
        dockTrailing = { showLabel, pill ->
            com.bivaydi.premium.core.ui.QuickCleanButton(
                onClean = quickClean, onLongPress = openMemory, showLabel = showLabel, pill = pill,
            )
        },
        dockHidden = webFull,
        dockBadge = { vertical -> LocksOffDockBadge(container.settings, vertical) },
        networkLabel = networkLabel,
        socPercent = state.snapshot.socPercent?.takeIf { !state.isDemo }?.toInt(),
        dockPosition = dockPos,
        // Ana ekran duvar kâğıdı (dock ve kartların altında; diğer sekmelerde yayla söner, OLED zemin kalır).
        backdrop = {
            com.bivaydi.premium.core.ui.WallpaperBackdrop(
                palette = palette, modifier = Modifier.fillMaxSize(),
                drive = homeMode == DriveMode.DRIVE, visible = selected == "home",
            )
        },
        // Klasik dock'ta bas-konuş mikrofonu (dock her zaman koyu katmanlı → koyu palet).
        dockAccessory = {
            CompositionLocalProvider(LocalApplePalette provides com.bivaydi.premium.core.ui.ApplePalette.Dark) {
                com.bivaydi.premium.extras.VoiceDockButton(
                    extras,
                    // Baloncuk içeriğe doğru açılır (dock'un üstüne ya da ekran dışına değil).
                    when (dockEdge) {
                        com.bivaydi.premium.core.ui.DockPosition.Left -> com.bivaydi.premium.feature.navigation.voice.VoiceBubblePlacement.End
                        com.bivaydi.premium.core.ui.DockPosition.Right -> com.bivaydi.premium.feature.navigation.voice.VoiceBubblePlacement.Start
                        com.bivaydi.premium.core.ui.DockPosition.Top -> com.bivaydi.premium.feature.navigation.voice.VoiceBubblePlacement.Below
                        com.bivaydi.premium.core.ui.DockPosition.Bottom -> com.bivaydi.premium.feature.navigation.voice.VoiceBubblePlacement.Above
                    },
                )
            }
        },
    ) { modifier ->
        // Bölünmüş ekran: tek ekranda yalnız içerik (eski davranış), açıkken iki bölme + sürüklenebilir ayırıcı.
        // Ekran girişi (HMI Kit yayı) sürüşte sadeleşir: LocalDriving.
        androidx.compose.runtime.CompositionLocalProvider(
            com.bivaydi.premium.core.ui.LocalDriving provides (homeMode == DriveMode.DRIVE),
        ) {
            com.bivaydi.premium.split.SplitScreenHost(
                controller = split, catalog = splitCatalog, landscape = landscape,
                modifier = modifier.then(Modifier.fillMaxSize()), content = tabContent,
            )
        }
        // Çoklu görev noktaları (iPadOS): tek ekranda üst ortada; dokununca bu içerik + son düzenle bölünmüş ekran açılır.
        // Üstünde kendi seçici/çubuğu olan ekranlarda gizli (TV: "Canlı TV · Film & Dizi", Medya: sekme çubuğu): noktaların
        // dokunma alanı seçicinin üst yarısını örtüyordu. Bölünmüş ekran dock'a uzun basarak ya da araç çubuğundan açılır.
        if (!split.active && !webFull && selected !in TOP_BAR_TABS && com.bivaydi.premium.split.SplitRouting.canPane(selected)) {
            val gutter = com.bivaydi.premium.core.ui.LocalCarMetrics.current.gutter
            Box(Modifier.fillMaxSize()) {
                com.bivaydi.premium.core.ui.SplitQuickControl(
                    onClick = { split.open() },
                    modifier = Modifier.align(androidx.compose.ui.Alignment.TopCenter)
                        .offset(y = -gutter),
                )
            }
        }
        UpdateBanner(container.updater)
        com.bivaydi.premium.carlink.DevChatBanner(container.devChat) { openDevChat() }
        com.bivaydi.premium.carlink.CarLinkChip(container.carLink, devChatUnread, { openDevChat() }) { selected = "bridge" }
        // "Kilitler kapalı" dock'ta durur (içeriğe binmez); dock çekilmişken (tam ekran web) sol üst köşede.
        if (webFull) LocksOffBadge(container.settings, androidx.compose.ui.Alignment.TopStart)
        // Telefon uygulaması uzak oturumu: görünür rozet (gizli izleme yok). Tam ekran webde LocksOffBadge içinde.
        if (!webFull) com.bivaydi.premium.link.PhoneLinkBadgeOverlay()
        // Kör nokta kamerası: aracın radarı uyarınca tüm sekmelerin üstünde köşede açılır (yalnız görüntü).
        com.bivaydi.premium.feature.launcher.BlindSpotCameraOverlay(state, container.settings, container.cameras, container.dashcam)
        // Nöbetçi uyarısı: üst ortada cam kart; "Olayı aç" → Nöbetçi › Olaylar.
        Box(Modifier.fillMaxSize().padding(top = 20.dp), contentAlignment = androidx.compose.ui.Alignment.TopCenter) {
            com.bivaydi.premium.feature.sentry.SentryAlertBanner(container.dashcamCoordinator, onOpen = {
                com.bivaydi.premium.feature.sentry.SentryTabRequest.pending.value = 1
                selected = "sentry"
            })
        }
    }
    }
    // TV: Canlı TV tam ekran / VOD oynatıcı (sinematik, dock'un da üstünde) ve yüzen mini oynatıcı (tek paylaşılan oynatıcı).
    if (!tvInCockpitSlot) {
        com.bivaydi.premium.feature.media.tv.TvOverlays(
            // Bir bölme TV'yi gösteriyorsa yüzen mini oynatıcı gizlenir (paylaşılan tek oynatıcı yüzeyi bölmede).
            container.tv, state, tvSelected = "iptv" in split.visible, onMini = iptvToMini, onOpenTv = { selected = "iptv" },
            lockedBadge = { LocksOffBadge(container.settings, androidx.compose.ui.Alignment.TopCenter) },
            miniInsets = when {
                cockpitOn -> androidx.compose.foundation.layout.PaddingValues(bottom = 112.dp)
                !landscape -> when (dockEdge) {
                    com.bivaydi.premium.core.ui.DockPosition.Top -> androidx.compose.foundation.layout.PaddingValues(top = 128.dp)
                    else -> androidx.compose.foundation.layout.PaddingValues(bottom = 128.dp)
                }
                else -> when (dockEdge) {
                    com.bivaydi.premium.core.ui.DockPosition.Left -> androidx.compose.foundation.layout.PaddingValues(start = 120.dp)
                    com.bivaydi.premium.core.ui.DockPosition.Right -> androidx.compose.foundation.layout.PaddingValues(end = 120.dp)
                    com.bivaydi.premium.core.ui.DockPosition.Top -> androidx.compose.foundation.layout.PaddingValues(top = dockReserve)
                    com.bivaydi.premium.core.ui.DockPosition.Bottom -> androidx.compose.foundation.layout.PaddingValues(bottom = dockReserve)
                }
            },
        )
    }
    // Uygulama Arşivi (klasik dock "Uygulamalar"): tam ekran, dock tarafından yayla büyür. Kokpit kendi dock'undan açar.
    com.bivaydi.premium.feature.launcher.applibrary.AppLibraryOverlay(
        visible = appLibrary, onDismiss = { appLibrary = false }, palette = palette,
        onOpenInternal = openInternal,
        origin = when (dockEdge) {
            com.bivaydi.premium.core.ui.DockPosition.Left -> androidx.compose.ui.graphics.TransformOrigin(0.04f, 0.5f)
            com.bivaydi.premium.core.ui.DockPosition.Right -> androidx.compose.ui.graphics.TransformOrigin(0.96f, 0.5f)
            com.bivaydi.premium.core.ui.DockPosition.Top -> androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
            com.bivaydi.premium.core.ui.DockPosition.Bottom -> androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
        },
    )
    // "Erişim ver" → DiLink ayar sayfasını gizliyorsa "ADB ile tek seferlik izin" sayfası (tek örnek).
    com.bivaydi.premium.feature.media.NotificationAccessSheetHost()
    // Telefon: sesli arama onayı (3 sn + İptal), seçim listesi, "arama başlatıldı" kartı (tüm ekranların üstünde).
    androidx.compose.runtime.CompositionLocalProvider(LocalApplePalette provides palette) { com.bivaydi.premium.phone.PhoneOverlayHost(palette) }
    }
    // Araç kontrol çubuğu (BYD çubuğunun görünümü, uygulamanın dilinde). Araca komut göndermez; bkz. CarBarHost.
    com.bivaydi.premium.carbar.CarBarHost(
        container = container,
        inCockpit = cockpitOn,
        outsideTempC = weather?.tempC,
        homeSelected = selected == "home" && !appLibrary,
        splitActive = split.active,
        hidden = webFull,
        onBack = {
            val d = backDispatcher
            if (d != null && d.hasEnabledCallbacks()) d.onBackPressed()
            else if (appLibrary) appLibrary = false
            else if (selected != "home") selected = SUBPAGE_PARENT[selected] ?: "home"
        },
        onHome = { appLibrary = false; selected = "home" },
        onAppLibrary = { appLibrary = true },
        onSplit = { appLibrary = false; split.toggle() },
        onSettings = { appLibrary = false; selected = "extras" },
        onVehicleControls = { appLibrary = false; selected = "comfort" },
    )
    }
    }
}

/** Yeni sürüm bildirimi: açılışta ve 6 saatte bir sunucuya bakar; "Güncelle" → indir, doğrula, Android kurulum penceresi. */
@Composable
private fun UpdateBanner(updater: AppUpdater) {
    val st by updater.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var dismissed by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            updater.check()
            delay(6 * 60 * 60 * 1000L)
        }
    }
    val p = LocalApplePalette.current
    val text: String; val action: String?
    when (val s = st) {
        is AppUpdater.State.Available -> {
            if (dismissed == s.versionCode) return
            text = "Yeni sürüm ${s.versionName} hazır"; action = "Güncelle"
        }
        is AppUpdater.State.Downloading -> { text = "Güncelleme indiriliyor %${s.percent}"; action = null }
        AppUpdater.State.NeedsPermission -> { text = "Ayarlarda \"bilinmeyen uygulamaları yükle\" iznini verip tekrar deneyin"; action = "Tekrar dene" }
        AppUpdater.State.Installing -> { text = "Kurulum penceresinde \"Yükle\"ye basın"; action = null }
        is AppUpdater.State.Failed -> { text = "Güncelleme: ${s.message}"; action = "Tekrar dene" }
        else -> return
    }
    androidx.compose.ui.window.Popup(alignment = androidx.compose.ui.Alignment.TopCenter) {
        androidx.compose.foundation.layout.Row(
            androidx.compose.ui.Modifier.padding(top = 18.dp).appleMaterial(p, 26.dp)
                .padding(horizontal = 22.dp, vertical = 12.dp),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            androidx.compose.material3.Text(text, style = textStyle(17.sp, androidx.compose.ui.text.font.FontWeight.SemiBold, p.label))
            action?.let { label -> PillButton(label, onClick = { scope.launch { updater.downloadAndInstall() } }, primary = true) }
            (st as? AppUpdater.State.Available)?.let { a ->
                androidx.compose.material3.Text("Sonra", style = textStyle(15.sp, androidx.compose.ui.text.font.FontWeight.Medium, p.secondaryLabel),
                    modifier = androidx.compose.ui.Modifier.clickable { dismissed = a.versionCode })
            }
        }
    }
}
