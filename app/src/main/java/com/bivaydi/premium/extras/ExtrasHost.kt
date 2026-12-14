package com.bivaydi.premium.extras

import android.content.Context
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.AppContainer
import com.bivaydi.premium.SentryForegroundService
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.CarLayoutMetrics
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.LocalCarMetrics
import com.bivaydi.premium.core.vehicle.extras.FatigueMonitor
import com.bivaydi.premium.core.vehicle.extras.FatigueText
import com.bivaydi.premium.core.vehicle.extras.GeoMath
import com.bivaydi.premium.core.vehicle.extras.HazardAhead
import com.bivaydi.premium.core.vehicle.extras.HomeArrivalDetector
import com.bivaydi.premium.core.vehicle.extras.HomeAssistantWebhook
import com.bivaydi.premium.core.vehicle.extras.MessageReadPolicy
import com.bivaydi.premium.core.vehicle.extras.RestRules
import com.bivaydi.premium.core.vehicle.extras.RoutineSuggestion
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.GpsSample
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.feature.launcher.cockpit.CarWashScreen
import com.bivaydi.premium.feature.launcher.cockpit.CockpitLaunchers
import com.bivaydi.premium.feature.launcher.cockpit.CockpitModePicker
import com.bivaydi.premium.feature.launcher.cockpit.FatigueCard
import com.bivaydi.premium.feature.launcher.cockpit.HazardChip
import com.bivaydi.premium.feature.launcher.cockpit.PLockLine
import com.bivaydi.premium.feature.launcher.cockpit.RestModeScreen
import com.bivaydi.premium.feature.launcher.cockpit.RouteSuggestionUi
import com.bivaydi.premium.feature.launcher.cockpit.ValetLockedPage
import com.bivaydi.premium.feature.media.IncomingMessages
import com.bivaydi.premium.feature.media.NowPlayingCard
import com.bivaydi.premium.feature.navigation.NavigationController
import com.bivaydi.premium.feature.navigation.RouteRequest
import com.bivaydi.premium.feature.navigation.voice.DefaultVoiceActions
import com.bivaydi.premium.feature.navigation.voice.PlaceKind
import com.bivaydi.premium.feature.navigation.voice.SavedPlace
import com.bivaydi.premium.feature.navigation.voice.VoiceActions
import com.bivaydi.premium.feature.navigation.voice.VoiceBubblePlacement
import com.bivaydi.premium.feature.navigation.voice.VoiceCommandButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * "Aşama 6" ekstralarının kökteki tek sahibi. HEPSİ UYGULAMA İÇİ: araca hiçbir komut yok.
 *  - sesli komut eylemleri (Vale'de kayıtlı yerler gizli),
 *  - Vale / Oto Yıkama / Mola geçişleri (yıkamada Nöbetçi duraklatılır, bitince geri açılır),
 *  - yorgunluk hatırlatıcısı, bozuk yol hafızası, rutin hedef önerisi, mesaj okuma, Home Assistant webhook'u.
 * Kökte `remember` ile bir kez oluşturulur; durum Compose state'tir.
 */
class ExtrasController(context: Context, val container: AppContainer, val nav: NavigationController) {
    private val app = context.applicationContext

    /** Kökteki sekme seçimi (sesli "AR aç / harita / kadran"). */
    var openTab: (String) -> Unit = {}

    // ---- canlı durum ----
    /** Yorgunluk kartı: o andaki kesintisiz sürüş süresi (ms); null = kart yok. */
    var fatigueAlertMs by mutableStateOf<Long?>(null)
    var hazardAhead by mutableStateOf<HazardAhead.Ahead?>(null)
    /** Haritadaki turuncu noktalar (yakındakiler, ≥2 isabet). */
    var mapHazards by mutableStateOf<List<Pair<Double, Double>>>(emptyList())
    var suggestion by mutableStateOf<RoutineSuggestion?>(null)

    internal val fatigue = FatigueMonitor()
    internal val arrival = HomeArrivalDetector()
    internal val messagePolicy = MessageReadPolicy()

    init {
        // Kendi rota geçmişimiz: Vale açıkken kaydedilmez (sürücünün rotaları sahibinin rutinini bozmasın).
        nav.onRouteRequested = { req ->
            if (!container.modes.valet.value) container.routes.record(req.latitude, req.longitude, req.name)
        }
    }

    // ---- sesli komut ----
    private val defaultActions = DefaultVoiceActions(
        context = app,
        settings = container.settings,
        nav = nav,
        gps = { container.vehicle.state.value.gps },
        speakFn = { container.voice.speak(it) },
        onOpenAr = { openTab("ar") },
        onOpenMap = { openTab("navigation") },
        onOpenDial = { openTab("cluster") },
        openClimate = {
            CockpitLaunchers.climateIntent(app, container.settings.climatePackage.value)?.let { CockpitLaunchers.start(app, it) } ?: false
        },
    )

    /** Vale açıkken kayıtlı Ev/İş gizli: "eve git" konumu açığa çıkarmaz. */
    val voiceActions: VoiceActions = object : VoiceActions by defaultActions {
        override fun savedPlace(kind: PlaceKind): SavedPlace? =
            if (container.modes.valet.value) null else defaultActions.savedPlace(kind)

        // Telefon: "X'i ara" → onaylı arama kartı / seçim listesi (PhoneOverlayHost); Vale'de rehber kapalı.
        override fun callContact(query: String): Pair<String, Boolean>? =
            if (container.modes.valet.value) "Vale modunda rehber kapalı" to false
            else com.bivaydi.premium.phone.PhoneHub.voiceCall(app, query)

        override fun openPhone(recents: Boolean, contacts: Boolean): Boolean {
            com.bivaydi.premium.phone.PhoneHub.tabRequest.value = when {
                recents -> com.bivaydi.premium.phone.PhoneTab.RECENTS
                contacts -> com.bivaydi.premium.phone.PhoneTab.CONTACTS
                else -> null
            }
            openTab(if (contacts) "contacts" else "phone")
            return true
        }
    }

    // ---- modlar ----
    fun startCarWash() {
        val armed = container.sentry.armed.value
        if (armed) SentryForegroundService.stop(app)
        container.modes.startCarWash(sentryArmed = armed)
    }

    fun finishCarWash() {
        val s = container.modes.finishCarWash()
        if (s?.sentryWasArmed == true) SentryForegroundService.start(app)
    }

    fun startRest() {
        val st = container.vehicle.state.value
        val real = !st.isDemo
        container.modes.startRest(
            socPercent = st.snapshot.socPercent?.takeIf { real && it.isFinite() },
            rangeKm = st.snapshot.rangeKm?.takeIf { real && it.isFinite() },
            gear = st.snapshot.gear.takeIf { real && it != Gear.UNKNOWN },
        )
        fatigueAlertMs = null
    }

    /** Rutin öneriyi rota olarak başlatır (GPS yoksa hedef bekletilir; kök ilk konumda ister). */
    fun startSuggestedRoute(s: RoutineSuggestion, name: String) {
        val req = RouteRequest(s.latitude, s.longitude, name)
        val g = container.vehicle.state.value.gps
        if (g != null) nav.requestRoute(g, req) else { nav.destination = req; nav.status = "GPS bekleniyor…" }
        suggestion = null
    }

    fun savedPlace(kind: PlaceKind): SavedPlace? = SavedPlace.parse(
        if (kind == PlaceKind.HOME) container.settings.homePlace.value else container.settings.workPlace.value,
    )

    /** Öneri → kart metni (Ev/İş'e 200 m içindeyse "Eve mi gidiyorsunuz?"). */
    fun suggestionUi(s: RoutineSuggestion): Pair<RouteSuggestionUi, String> {
        fun near(kind: PlaceKind) = savedPlace(kind)?.let { GeoMath.distanceM(it.latitude, it.longitude, s.latitude, s.longitude) <= 200.0 } == true
        return when {
            near(PlaceKind.HOME) -> RouteSuggestionUi("Eve mi gidiyorsunuz?", "Bu saatte genelde · rota için dokunun", RouteSuggestionUi.Kind.HOME) to "Ev"
            near(PlaceKind.WORK) -> RouteSuggestionUi("İşe mi gidiyorsunuz?", "Bu saatte genelde · rota için dokunun", RouteSuggestionUi.Kind.WORK) to "İş"
            else -> {
                val name = s.name ?: "Sık gidilen hedef"
                RouteSuggestionUi(name, "Bu saatte genelde buraya · rota için dokunun", RouteSuggestionUi.Kind.OTHER) to name
            }
        }
    }

    fun hazardChipText(a: HazardAhead.Ahead): String =
        "${a.point.label.uppercase(Locale("tr", "TR"))} · ${a.distanceM} m"
}

/** Oto Yıkama ya da Mola açık mı (kök bu durumda yalnız tam ekran mod ekranını çizer). */
@Composable
fun rememberFullScreenMode(container: AppContainer): Boolean {
    val wash by container.modes.carWash.collectAsStateWithLifecycle()
    val rest by container.modes.rest.collectAsStateWithLifecycle()
    return wash != null || rest != null
}

/**
 * Tam ekran mod ekranı. Altındaki arayüz (AR / kör nokta kameraları, harita) hiç çizilmez → kameralar kapanır;
 * kökteki navigasyon/HUD döngüleri sürer. Dokunma: yıkamada yalnız "Bitir".
 */
@Composable
fun ExtrasModeScreen(x: ExtrasController, state: VehicleState, palette: ApplePalette) {
    val modes = x.container.modes
    val wash by modes.carWash.collectAsStateWithLifecycle()
    val rest by modes.rest.collectAsStateWithLifecycle()
    val keepOn by x.container.extras.restKeepScreenOn.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalApplePalette provides palette) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val m = remember(maxHeight) { CarLayoutMetrics.fromHeight(maxHeight) }
            CompositionLocalProvider(LocalCarMetrics provides m) {
                val w = wash
                val r = rest
                when {
                    w != null -> CarWashScreen(w, onFinish = x::finishCarWash)
                    r != null -> RestModeScreen(
                        session = r,
                        socPercent = state.snapshot.socPercent?.takeIf { !state.isDemo },
                        rangeKm = state.snapshot.rangeKm?.takeIf { !state.isDemo },
                        isDemo = state.isDemo,
                        keepScreenOn = keepOn,
                        onFinish = modes::finishRest,
                        mediaSlot = { mod -> NowPlayingCard(mod) },
                    )
                }
            }
        }
    }
}

/** Mod seçici + P-Kilidi satırı (Kokpit "Aracım" kartı). */
@Composable
fun CockpitCarCardModes(x: ExtrasController, state: VehicleState) {
    Column {
        CockpitModePicker(
            modes = x.container.modes,
            stationary = RestRules.canStart(state.displaySpeedKmh),
            onStartCarWash = x::startCarWash,
            onStartRest = x::startRest,
            modifier = Modifier.padding(top = 8.dp),
        )
        PLockLine(Modifier.padding(top = 12.dp))
    }
}

/** Dock mikrofonu: ayar kapalıysa / tanıma servisi yoksa hiç çizilmez. */
@Composable
fun VoiceDockButton(x: ExtrasController, placement: VoiceBubblePlacement) {
    val on by x.container.settings.voiceCommandsEnabled.collectAsStateWithLifecycle()
    VoiceCommandButton(actions = x.voiceActions, enabled = on, bubble = placement)
}

/** Vale açıkken bu sayfalar PIN ister (ayarlar, yolculuk geçmişi, Nöbetçi olayları, bağlantı). */
val VALET_LOCKED_PAGES = setOf("hud", "bridge", "telemetry", "sentry", "extras", "devchat", "automations", "phone", "contacts")

@Composable
fun valetLocks(container: AppContainer, page: String): Boolean {
    val valet by container.modes.valet.collectAsStateWithLifecycle()
    return valet && page in VALET_LOCKED_PAGES
}

@Composable
fun ValetLockedScreen(container: AppContainer, modifier: Modifier) = ValetLockedPage(container.modes, modifier)

/**
 * Arka plan döngüleri + üstte açılan küçük kartlar (Popup; yerleşimi itmez). Kökte bir kez çağrılır.
 * [classic] = Kokpit değil (Kokpit bozuk yol çipini kendi harita kartında gösterir).
 */
@Composable
fun ExtrasRuntime(x: ExtrasController, state: VehicleState, palette: ApplePalette, classic: Boolean) {
    val c = x.container
    val fatigueOn by c.extras.fatigueReminder.collectAsStateWithLifecycle()
    val hazardsOn by c.extras.roadHazards.collectAsStateWithLifecycle()
    val routineOn by c.extras.routineSuggestions.collectAsStateWithLifecycle()
    val readMessages by c.extras.readMessages.collectAsStateWithLifecycle()
    val haOn by c.extras.homeAssistantEnabled.collectAsStateWithLifecycle()
    val valet by c.modes.valet.collectAsStateWithLifecycle()
    val wash by c.modes.carWash.collectAsStateWithLifecycle()
    val rest by c.modes.rest.collectAsStateWithLifecycle()
    val points by c.hazards.points.collectAsStateWithLifecycle()

    // 1) Yorgunluk: 5 sn'de bir GPS hızı (taze değilse 0). Yıkama/Mola'da sayılmaz.
    LaunchedEffect(fatigueOn) {
        if (!fatigueOn) { x.fatigue.reset(); x.fatigueAlertMs = null; return@LaunchedEffect }
        var pendingSpeech: String? = null
        var pendingUntil = 0L
        while (true) {
            val now = System.currentTimeMillis()
            val s = c.vehicle.state.value
            val speed = s.gps?.takeIf { (s.gpsFixAge()) < 5_000 }?.speedKmh ?: 0f
            val paused = c.modes.carWash.value != null || c.modes.rest.value != null
            val alert = x.fatigue.onSample(now, if (paused) 0f else speed)
            if (alert != null) {
                x.fatigueAlertMs = alert
                pendingSpeech = FatigueText.speech(alert)
                pendingUntil = now + 60_000
            }
            // Manevra anonsunu kesmez: TTS boşalana kadar (en çok 1 dk) yeniden dener.
            pendingSpeech?.let { if (c.voice.speakLowPriority(it) || now > pendingUntil) pendingSpeech = null }
            delay(5_000)
        }
    }
    // Kart 30 sn sonra kendiliğinden kapanır.
    LaunchedEffect(x.fatigueAlertMs) { if (x.fatigueAlertMs != null) { delay(30_000); x.fatigueAlertMs = null } }

    // 2) Bozuk yol hafızası + 3) Home Assistant eve varış: her GPS örneğinde.
    LaunchedEffect(hazardsOn, haOn, valet, wash) {
        c.vehicle.gpsSamples.collect { g ->
            c.hazards.lastGps = g
            if (g == null) { c.hazards.setActive(false); x.hazardAhead = null; return@collect }
            c.hazards.setActive(hazardsOn && wash == null && g.speedKmh >= 15f)
            x.hazardAhead = if (hazardsOn) {
                HazardAhead.find(c.hazards.points.value, g.latitude, g.longitude, g.bearing, g.hasBearing, g.speedKmh)
            } else null
            if (haOn && !valet) checkArrival(x, g)
        }
    }
    LaunchedEffect(hazardsOn) { if (!hazardsOn) c.hazards.setActive(false) }

    // Haritadaki noktalar: yakın (15 km) ve ≥2 isabet; 30 sn'de bir ya da liste değişince.
    LaunchedEffect(points, hazardsOn) {
        while (true) {
            val g = c.vehicle.state.value.gps
            x.mapHazards = if (!hazardsOn || g == null) emptyList() else points.asSequence()
                .filter { it.hits >= 2 }
                .map { it to GeoMath.distanceM(g.latitude, g.longitude, it.latitude, it.longitude) }
                .filter { it.second <= 15_000.0 }
                .sortedBy { it.second }
                .take(400)
                .map { it.first.latitude to it.first.longitude }
                .toList()
            delay(30_000)
        }
    }

    // 4) Rutin hedef önerisi: rota yokken dakikada bir; Vale'de hiç.
    LaunchedEffect(routineOn, valet) {
        while (true) {
            val g = c.vehicle.state.value.gps
            x.suggestion = if (routineOn && !valet && x.nav.route == null && x.nav.destination == null) {
                c.routes.predict(System.currentTimeMillis(), g?.latitude, g?.longitude)
            } else null
            delay(60_000)
        }
    }

    // 5) Mesajları sesli oku: yalnız ayar açık ve Vale kapalıyken dinleyici iletir; manevra anonsu/yakın manevra varken okunmaz.
    LaunchedEffect(readMessages, valet) {
        IncomingMessages.enabled = readMessages && !valet
        if (!IncomingMessages.enabled) return@LaunchedEffect
        IncomingMessages.messages.collect { msg ->
            val soon = (x.nav.liveInstruction?.distanceMeters ?: Int.MAX_VALUE) <= 400
            val text = x.messagePolicy.shouldRead(
                msg, System.currentTimeMillis(), enabled = true, valet = c.modes.valet.value,
                guidanceBusy = soon || c.voice.guidanceBusy(),
            )
            if (text != null) c.voice.speakLowPriority(text)
        }
    }

    // 6) Mola: vites değişince biter (yalnız gerçek vites verisiyle).
    val gear = state.snapshot.gear.takeIf { !state.isDemo }
    LaunchedEffect(rest, gear) {
        val r = rest ?: return@LaunchedEffect
        if (RestRules.shouldEnd(r.startGear, gear)) c.modes.finishRest()
    }

    // Üst kartlar (Popup): yorgunluk önerisi; klasik düzende bozuk yol çipi.
    CompositionLocalProvider(LocalApplePalette provides palette) {
        val alert = x.fatigueAlertMs
        if (alert != null && wash == null && rest == null) {
            Popup(alignment = Alignment.TopCenter) {
                FatigueCard(
                    drivingText = FatigueText.durationSince(alert),
                    canRest = RestRules.canStart(state.displaySpeedKmh),
                    onRest = x::startRest,
                    onDismiss = { x.fatigueAlertMs = null },
                    modifier = Modifier.padding(top = 24.dp),
                )
            }
        }
        val ahead = x.hazardAhead
        if (classic && ahead != null && wash == null && rest == null) {
            Popup(alignment = Alignment.TopCenter) {
                HazardChip(x.hazardChipText(ahead), Modifier.padding(top = if (alert != null) 160.dp else 24.dp))
            }
        }
    }
}

private fun VehicleState.gpsFixAge(): Long = gpsFixAgeMs ?: Long.MAX_VALUE

/** Eve varış: kayıtlı Ev'e 300 m kala bir kez webhook (yalnız kullanıcının kendi sunucusu). */
private suspend fun checkArrival(x: ExtrasController, g: GpsSample) {
    val home = x.savedPlace(PlaceKind.HOME) ?: return
    val url = x.container.extras.homeAssistantUrl.value
    if (!HomeAssistantWebhook.isValidUrl(url)) return
    if (g.accuracyM > 50f) return
    val d = GeoMath.distanceM(g.latitude, g.longitude, home.latitude, home.longitude)
    if (!x.arrival.onDistance(d)) return
    withContext(Dispatchers.IO) {
        HomeAssistantWebhook.post(url)
            .onFailure { android.util.Log.w("BivaydiHA", "Webhook gönderilemedi: ${it.message}") }
    }
}

/** Ayarlar'daki "Test gönder" için (eşzamansız). */
fun ExtrasController.sendHomeAssistantTest(onResult: (String) -> Unit) {
    val url = container.extras.homeAssistantUrl.value
    container.scope.launch {
        val r = withContext(Dispatchers.IO) { HomeAssistantWebhook.post(url) }
        val text = r.fold({ code -> if (code in 200..299) "Gönderildi (HTTP $code)" else "Sunucu yanıtı: HTTP $code" }, { "Gönderilemedi: ${it.message ?: "ağ hatası"}" })
        withContext(Dispatchers.Main) { onResult(text) }
    }
}
