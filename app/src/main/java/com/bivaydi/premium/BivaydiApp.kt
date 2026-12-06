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

    /** Uzaktan Tanılama Bağlantısı (varsayılan kapalı; yalnız sahibi açar, 3 sa sonra / Vale'de kapanır). */
    val carLink by lazy { com.bivaydi.premium.carlink.CarLinkManager(app, this) }
    /** Geliştiriciye Yaz (CarLink üzerinden; yalnız bağlantı açıkken gönderir/yoklar). */
    val devChat by lazy { com.bivaydi.premium.carlink.DevChatManager(app, this) }

    fun start() {
        vehicle.start()
        routeServer.start()
        carLink.start()
        devChat.start()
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

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.start()
    }
}
