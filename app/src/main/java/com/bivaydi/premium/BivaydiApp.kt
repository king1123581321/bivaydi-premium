package com.bivaydi.premium

import android.app.Application
import com.bivaydi.premium.core.vehicle.GpsTelemetryTracker
import com.bivaydi.premium.core.vehicle.VehicleTelemetryRepository
import com.bivaydi.premium.core.vehicle.audio.DecibelMonitor
import com.bivaydi.premium.core.vehicle.camera.CameraRepository
import com.bivaydi.premium.core.vehicle.camera.DashcamLoopController
import com.bivaydi.premium.core.vehicle.hud.HudBroadcaster
import com.bivaydi.premium.core.vehicle.net.ConnectivityDiagnostics
import com.bivaydi.premium.core.vehicle.net.MdnsDiagnosticsScanner
import com.bivaydi.premium.core.vehicle.sentry.SentryImpactDetector
import com.bivaydi.premium.core.vehicle.sentry.SentryRepository
import com.bivaydi.premium.core.vehicle.settings.AppSettings
import com.bivaydi.premium.feature.navigation.RouteHttpServer
import com.bivaydi.premium.feature.navigation.RouteInbox
import com.bivaydi.premium.feature.navigation.VoiceGuide
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Basit elle bağımlılık kabı (Hilt/Dagger yok → daha küçük APK, daha az bağımlılık). */
class AppContainer(app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = AppSettings(app)
    val gps = GpsTelemetryTracker(app)
    val vehicle = VehicleTelemetryRepository(scope, gps)
    val cameras = CameraRepository(app)
    val dashcam = DashcamLoopController(app)
    val sentry = SentryRepository(app, scope, SentryImpactDetector(app), dashcam)
    /** Dashcam + Nöbetçi: kayıt modu, klip uzunluğu, kota, sert fren koruması, kişi/hayvan/araç algısı (araca yazma yok). */
    val dashcamSettings = com.bivaydi.premium.core.vehicle.dashcam.DashcamSettings(app)
    val dashcamCoordinator by lazy {
        com.bivaydi.premium.core.vehicle.dashcam.DashcamCoordinator(
            app, scope, vehicle.state, settings, dashcamSettings,
            com.bivaydi.premium.core.vehicle.dashcam.DashcamClipStore(app), dashcam, cameras, sentry,
            detector = com.bivaydi.premium.feature.navigation.vision.SentryVision(app),
            notifier = com.bivaydi.premium.dashcam.SentryEventNotifier(app, { carLink }, { phoneLink }),
            arCameraId = {
                app.getSharedPreferences(com.bivaydi.premium.feature.navigation.ArAutoController.PREFS, android.content.Context.MODE_PRIVATE)
                    .getString(com.bivaydi.premium.feature.navigation.ArAutoController.KEY_CAMERA, null)
            },
        )
    }
    val decibel = DecibelMonitor(app)
    val connectivity = ConnectivityDiagnostics(app)
    val mdns = MdnsDiagnosticsScanner(app)
    val hud = HudBroadcaster(app)
    /** Uygulama içi güncelleme (sahibinin Oracle sunucusu). */
    val updater = com.bivaydi.premium.AppUpdater(app)
    val routeServer = RouteHttpServer(8765) { RouteInbox.submit(it) }
    /** Türkçe/İngilizce TextToSpeech sesli yönlendirme (ilk kullanımda başlatılır). */
    val voice by lazy { VoiceGuide(app) }

    // ---- Aşama 6 ekstraları (hepsi uygulama içi; araca yazma yok) ----
    /** Ekstraların tercihleri (yorgunluk, bozuk yol, rutin hedef, mesaj okuma, Home Assistant). */
    val extras = com.bivaydi.premium.core.vehicle.extras.ExtrasSettings(app)
    /** Vale / Oto Yıkama / Mola modları (PIN yalnız SHA-256 + tuz). */
    val modes = com.bivaydi.premium.core.vehicle.extras.CockpitModes(app)
    /** Bozuk yol hafızası (ivmeölçer + GPS; yalnız bu cihazda JSON dosyası). */
    val hazards = com.bivaydi.premium.core.vehicle.extras.RoadHazardRecorder(app, scope)
    /** Kendi rota geçmişimiz (rutin hedef önerisi; yalnız bu cihazda). */
    val routes = com.bivaydi.premium.core.vehicle.extras.RouteHistoryStore(app)
    /** Otomasyonlar ve kısayollar (yalnız uygulama içi eylemler; araca yazma yok). */
    val automation by lazy { com.bivaydi.premium.automation.AutomationRunner(app, this) }
    /**
     * Araç konfor komutları (CLAUDE.md 2026-12-14): ana anahtar varsayılan KAPALI; yalnız OEM arayüzü (CarPropertyManager),
     * ComfortControlPolicy koşulları, her komut günlükte. Sürüş dinamiği komutu yok.
     */
    val comfort by lazy { com.bivaydi.premium.core.vehicle.control.ComfortController(app, scope, settings, vehicle.state) }

    /** Uzaktan Tanılama Bağlantısı (varsayılan kapalı; yalnız sahibi açar, 3 sa sonra / Vale'de kapanır). */
    val carLink by lazy { com.bivaydi.premium.carlink.CarLinkManager(app, this) }
    /**
     * Telefon uygulaması bağlantısı (varsayılan kapalı; sahibin Oracle sunucusu sinyal taşır, medya P2P). Uzak oturum
     * açıkken araç ekranında görünür rozet. Komutlar beyaz liste; konfor yalnız klima ve ComfortController'dan geçer.
     */
    val phoneLink by lazy { com.bivaydi.premium.link.PhoneLinkManager(app, this) }
    /** Geliştiriciye Yaz (CarLink üzerinden; yalnız bağlantı açıkken gönderir/yoklar). */
    val devChat by lazy { com.bivaydi.premium.carlink.DevChatManager(app, this) }

    /** IPTV kanal listesi: açılışta önbellekten anında, arka planda iptv-org'dan yenileme (uygulama açıkken 6 sa'te bir). */
    val iptvRepository = com.bivaydi.premium.feature.media.iptv.IptvRepository(app, scope)
    /** Uygulama ölçeğinde tek IPTV oynatıcısı (tam / orta / mini aynı örnek). Oynatıcı ilk kanalda oluşturulur. */
    val iptv by lazy { com.bivaydi.premium.feature.media.iptv.IptvPlayerController(app, iptvRepository, player) }
    /** Paylaşılan tek ExoPlayer (Canlı TV + Film & Dizi; Tam / Orta / Mini aynı örnek). */
    val player by lazy { com.bivaydi.premium.feature.media.player.MediaPlayerController(app) }
    /** Film & Dizi kataloğu (yalnız kamu malı / açık lisans + kullanıcının kendi sunucuları); TV sekmesi açılınca eşitlenir. */
    val vodRepository by lazy { com.bivaydi.premium.feature.media.vod.VodRepository(app, scope) }
    val vod by lazy { com.bivaydi.premium.feature.media.vod.VodController(app, vodRepository, player) }
    /** "TV" merkezi: Canlı TV · Film & Dizi. */
    val tv by lazy { com.bivaydi.premium.feature.media.tv.TvHub(app, iptv, vod, player) }
    /** Kabin ses paketleri (varsayılan kapalı; yalnız uygulamanın medya çıkışı, araca yazma yok). */
    val cabinSound = com.bivaydi.premium.feature.media.sound.CabinSoundController(app, scope, vehicle.state)
    /** Yol bilgisayarı: 0–100, sürüş puanı, eğim, yolculuk/şarj günlüğü, SIM verisi (salt okunur; widget'lar StateFlow'larını okur). */
    val tripComputer = com.bivaydi.premium.core.vehicle.tripcomputer.TripComputer(app, scope, vehicle)

    /**
     * İlk karede gerçekten gereken: araç/GPS durumu (hız, vites → sürüş kilitleri, ana ekran düzeni). Geri kalanı
     * [deferredSteps] ile ilk kareden sonra kademeli başlar (bkz. [StartupTimeline], docs/performance.md).
     */
    fun startCritical() {
        StartupTimeline.section("vehicle.start") { vehicle.start() }
    }

    /**
     * İlk kareden sonra sırayla başlatılanlar (her biri ayrı ana iş parçacığı mesajında, ~120 ms arayla).
     * Sıra: kayıt/güvenlik önce (dashcam), sonra kullanıcıya görünen yan özellikler, en son ağ yenilemeleri.
     */
    fun deferredSteps(): List<Pair<String, () -> Unit>> = listOf(
        startupStep("dashcam") { dashcamCoordinator.start() },
        startupStep("tripComputer") { tripComputer.start() },
        startupStep("comfort") { comfort.start() },
        startupStep("automation") { automation.start() },
        startupStep("cabinSound") { cabinSound.start() },
        startupStep("routeServer") { routeServer.start() },
        startupStep("carLink") { carLink.start() },
        startupStep("phoneLink") { phoneLink.start() },
        startupStep("devChat") { devChat.start() },
        startupStep("iptvCatalog") { iptvRepository.start() },
    )

    /** Eski çağıranlar için: her şeyi hemen başlatır (açılış yolunda KULLANILMAZ). */
    fun start() {
        startCritical()
        deferredSteps().forEach { (_, step) -> step() }
    }

    fun onPermissionsChanged() {
        vehicle.restartGps()
        vehicle.restartCarProperty()
    }
}

/** Dış olaylardan (ör. iPhone USB ile takıldı) açılacak sekme isteği. */
object TabRequests {
    val pending = MutableStateFlow<String?>(null)
}

class BivaydiApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            com.bivaydi.premium.core.vehicle.memory.MemoryTrimRegistry.trimAll(aggressive = level >= TRIM_MEMORY_COMPLETE)
        }
    }

    override fun onCreate() {
        android.os.Trace.beginSection("bivaydi.Application.onCreate")
        try {
            super.onCreate()
            // Arka plan döngülerinin temposu (ön plan / ekran / ısınma) — yalnız dinleyici kaydı, ucuz.
            com.bivaydi.premium.core.vehicle.perf.RuntimePace.install(this)
            // Yüzen bivaydi: orta ekran etkinliği görünür mü (yalnız dinleyici kaydı, ucuz).
            com.bivaydi.premium.floating.FloatingOverlay.install(this)
            container = StartupTimeline.section("AppContainer") { AppContainer(this) }
            container.startCritical()
            // İlk karede gerekmeyenler: ilk kare çizildikten sonra (ya da en geç 2,5 sn) kademeli.
            StartupTimeline.scheduleDeferred(deferredSteps())
        } finally {
            android.os.Trace.endSection()
        }
        // "Erişim ver" ADB sayfası: kabuk UID 2000/0 ise izni tek dokunuşla verebilsin.
        com.bivaydi.premium.feature.media.NotificationAccess.privileged = object : com.bivaydi.premium.feature.media.PrivilegedRunner {
            override fun isPrivileged(): Boolean = com.bivaydi.premium.memory.PrivilegedShell.isPrivileged()
            override fun run(command: String): String? = com.bivaydi.premium.memory.PrivilegedShell.run(command)
        }
    }

    /** Uygulama düzeyindeki ertelenmiş başlatmalar + kapsayıcınınkiler. */
    private fun deferredSteps(): List<Pair<String, () -> Unit>> = listOf(
        // "Ana ekran tuşu bivaydi'yi açsın" (varsayılan kapalı): açık + izinler tamamsa yönlendirme servisini başlat.
        startupStep("homeRedirect") { com.bivaydi.premium.home.HomeRedirect.sync(this) },
        // "Uygulamaların üstünde göster" (varsayılan kapalı): açık + izin varsa yüzen panel servisini başlat.
        startupStep("floating") { com.bivaydi.premium.floating.FloatingOverlay.sync(this) },
        // Şimdi Çalınıyor: bildirim erişimi olmadan Spotify yayınlarını dinle (Spotify'da "Cihaz yayın durumu" açıksa)
        // ve medya tuşları için bağlamı bağla.
        startupStep("spotifyBridge") { com.bivaydi.premium.feature.media.SpotifyBridge.start(this) },
    ) + container.deferredSteps() + listOf(
        // Uygulama içi yerel ADB: daha önce araç ekranında onaylandıysa sessizce (pencere açmadan) bağlan (IO'da).
        startupStep("localAdb") { com.bivaydi.premium.core.vehicle.adb.LocalAdb.get(this).autoConnect() },
        // Bellek temizleyici kendi içinde 20 sn bekler; yalnız zamanlayıcıyı kurar.
        startupStep("memoryCleaner") { com.bivaydi.premium.memory.MemoryCleaner.get(this).start() },
        // "Her yerde" sistem çubuğu gizleme: ayar açıksa ADB ile yeniden doğrula (değer kalıcıdır; yalnız durum okunur).
        startupStep("systemBar") { com.bivaydi.premium.carbar.SystemBarHider.get(this).refreshAsync() },
    )
}
