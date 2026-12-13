package com.bivaydi.premium.feature.launcher

import android.content.Context
import android.graphics.SurfaceTexture
import android.os.SystemClock
import android.util.Log
import com.bivaydi.premium.core.vehicle.camera.BlindSpotSide
import com.bivaydi.premium.core.vehicle.camera.DashcamLoopController
import com.bivaydi.premium.core.vehicle.camera.DashcamState
import com.bivaydi.premium.core.vehicle.camera.PreviewState
import com.bivaydi.premium.core.vehicle.camera.SignalCameraConfig
import com.bivaydi.premium.core.vehicle.camera.SignalCameraDiagLine
import com.bivaydi.premium.core.vehicle.camera.SignalCameraFrame
import com.bivaydi.premium.core.vehicle.camera.SignalCameraGate
import com.bivaydi.premium.core.vehicle.camera.SignalCameraRetry
import com.bivaydi.premium.core.vehicle.camera.SignalCameraSession
import com.bivaydi.premium.core.vehicle.camera.SignalCameraTick
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.core.vehicle.settings.AppSettings
import com.bivaydi.premium.core.vehicle.settings.SignalCameraSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Pencerenin kamera durumu (yalnız görünüm için). */
enum class SignalCameraFeed { OPENING, STREAMING, UNAVAILABLE, BUSY }

data class SignalCameraUi(
    val frame: SignalCameraFrame,
    val config: SignalCameraConfig,
    val feed: SignalCameraFeed,
    val bufferWidth: Int,
    val bufferHeight: Int,
    val clusterLive: Boolean,
)

/**
 * Sinyal kamerasının süreç tekili koordinatörü: tek karar döngüsü (~4 Hz, [SignalCameraGate]) ve tek kamera oturumu
 * ([SignalCameraSession]); gösterge katmanı ve orta ekran penceresi aynı görüntüyü paylaşır.
 *
 * Kullanıcı sayımı: pencereler [acquire]/[release] eder; kimse kalmayınca döngü durur, kamera kapanır.
 * Pencere kapanınca ([frame] null) kamera da kapanır. Kamera açılamazsa sessizce düşülür: pencere yön okuyla
 * kalır, [diag] satırına neden yazılır, aynı kimlik [SignalCameraRetry.BACKOFF_MS] boyunca yeniden denenmez.
 * Sinyal ve radar yalnız OKUNUR; araca hiçbir komut gönderilmez.
 */
object SignalCameraHub {
    private const val TAG = "BivaydiSignalCam"
    private const val TICK_MS = 250L
    private const val TEST_MS = 6_000L

    private val _ui = MutableStateFlow<SignalCameraUi?>(null)
    val ui: StateFlow<SignalCameraUi?> = _ui.asStateFlow()

    private val _diag = MutableStateFlow("")
    /** Tek satırlık tanılama (ayar ekranında görünür). */
    val diag: StateFlow<String> = _diag.asStateFlow()

    /** Son okunan araç durumu: pencereler her kompozisyonda besler. */
    @Volatile var latest: VehicleState? = null

    /** Eşleme sihirbazı kendi önizlemesiyle kamerayı tutarken pencere açılmaz (aynı kimliği iki kez açmayız). */
    @Volatile var wizardActive: Boolean = false

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val gate = SignalCameraGate()
    private val retry = SignalCameraRetry()
    private var users = 0
    private var job: Job? = null
    private var session: SignalCameraSession? = null
    private var dashcam: DashcamLoopController? = null
    private var lastFailure: String? = null
    private var lastWanted: String? = null
    private var testSide: BlindSpotSide? = null
    private var testUntilMs = 0L

    /** Ana iş parçacığından. */
    fun acquire(context: Context, settings: AppSettings, dash: DashcamLoopController?) {
        if (dash != null) dashcam = dash
        users++
        if (job != null) return
        val app = context.applicationContext
        val sig = SignalCameraSettings.get(app)
        session = SignalCameraSession(app, "signal-cam")
        job = scope.launch {
            while (true) {
                runCatching { step(sig, settings) }.onFailure { Log.w(TAG, "Sinyal kamerası adımı", it) }
                // Kör nokta: arka planda da hızlı kalmalı → yalnız ısınmada seyrekleşir.
                delay(com.bivaydi.premium.core.vehicle.perf.RuntimePace.thermalScaled(TICK_MS))
            }
        }
    }

    fun release() {
        users = (users - 1).coerceAtLeast(0)
        if (users > 0) return
        job?.cancel(); job = null
        session?.release(); session = null
        lastWanted = null
        gate.reset()
        _ui.value = null
    }

    fun attachSurface(key: Any, texture: SurfaceTexture) {
        session?.attach(key, texture) ?: texture.release()
    }

    /** [texture] verilirse oturumdan ayrıldıktan sonra bırakılır (TextureView'a `false` döndürüldü). */
    fun detachSurface(key: Any, texture: SurfaceTexture?) {
        val s = session
        if (s != null) s.detach(key, texture) else runCatching { texture?.release() }
    }

    /** Ayarlardaki "Dene": sinyal olmadan [TEST_MS] boyunca o tarafın penceresini açar (yalnız görüntü). */
    fun test(side: BlindSpotSide) {
        testSide = side
        testUntilMs = SystemClock.elapsedRealtime() + TEST_MS
    }

    private fun step(sig: SignalCameraSettings, settings: AppSettings) {
        val cfg = sig.config(settings)
        val state = latest ?: return
        val now = SystemClock.elapsedRealtime()
        var tick: SignalCameraTick = gate.update(cfg, state, System.currentTimeMillis(), now)
        val ts = testSide
        if (ts != null && now < testUntilMs && cfg.cameraFor(ts).isNotBlank() && tick.frame == null) {
            tick = tick.copy(frame = SignalCameraFrame(ts, cfg.cameraFor(ts), alerting = false, signalActive = true, signalSinceMs = testUntilMs - TEST_MS), block = null)
        } else if (ts != null && now >= testUntilMs) testSide = null
        if (wizardActive) tick = tick.copy(frame = null)

        val frame = tick.frame
        val clusterLive = ClusterDiagnostics.state.value.displayId != null || ClusterCastState.occupiedDisplayId != null
        val dashHolds = when (val d = dashcam?.state?.value) {
            is DashcamState.Previewing -> d.cameraId == frame?.cameraId
            is DashcamState.Recording -> d.cameraId == frame?.cameraId
            else -> false
        }

        val s = session
        val camState = s?.state?.value
        val id = frame?.cameraId
        // Oturum durumu bir önceki adımda istenen kimliğe aittir.
        val prev = lastWanted
        if (prev != null && camState is PreviewState.Failed) {
            retry.failed(prev, now)
            lastFailure = "kamera $prev açılamadı: ${camState.message}"
            Log.i(TAG, lastFailure!!)
        }
        if (camState is PreviewState.Streaming && prev != null) { retry.succeeded(prev); lastFailure = null }
        val wanted = id?.takeIf { !dashHolds && retry.mayOpen(it, now) && !(camState is PreviewState.Failed && it == prev) }
        s?.setCamera(wanted)
        lastWanted = wanted

        _ui.value = frame?.let {
            val feed = when {
                dashHolds -> SignalCameraFeed.BUSY
                camState is PreviewState.Streaming -> SignalCameraFeed.STREAMING
                camState is PreviewState.Failed -> if (camState.busy) SignalCameraFeed.BUSY else SignalCameraFeed.UNAVAILABLE
                wanted == null -> SignalCameraFeed.UNAVAILABLE
                else -> SignalCameraFeed.OPENING
            }
            val size = (camState as? PreviewState.Streaming)?.size
            SignalCameraUi(it, cfg, feed, size?.width ?: 1280, size?.height ?: 720, clusterLive)
        }
        _diag.value = SignalCameraDiagLine.of(tick, lastFailure ?: if (dashHolds) "kamera dashcam'de" else null, clusterLive, cfg.target)
    }
}
