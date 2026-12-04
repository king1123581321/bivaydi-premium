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
    val routeServer = RouteHttpServer(8765) { RouteInbox.submit(it) }

    fun start() {
        vehicle.start()
        routeServer.start()
    }

    fun onPermissionsChanged() {
        vehicle.restartGps()
    }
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
