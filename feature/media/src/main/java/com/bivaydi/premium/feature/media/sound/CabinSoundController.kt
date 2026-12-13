package com.bivaydi.premium.feature.media.sound

import android.content.Context
import android.os.SystemClock
import com.bivaydi.premium.core.vehicle.SafetyOverride
import com.bivaydi.premium.core.vehicle.model.VehicleState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** P'deki deneme ekranının anlık durumu. */
data class CabinSoundPreview(val throttle: Float = 0f, val brake: Float = 0f, val speedKmh: Float = 0f, val load: Float = 0f)

/**
 * Kabin ses paketlerinin yöneticisi. Özellik kapalıyken ve deneme yokken hiçbir döngü/iş parçacığı çalışmaz.
 * Açıkken: araç durumundan hız + yük kestirir (güç doğrulanmışsa güç, yoksa hız türevi), ses ortamına göre düzeyi
 * ayarlar ve [CabinSoundEngine]'i besler. Duyulur durumda 20 Hz, sessizken 2,5 Hz yoklar.
 */
class CabinSoundController(
    context: Context,
    private val scope: CoroutineScope,
    private val vehicle: StateFlow<VehicleState>,
) {
    private val app = context.applicationContext
    val settings = CabinSoundSettings(app)
    private val engine by lazy { CabinSoundEngine(app) }
    private val probe by lazy { AudioEnvironmentProbe(app) }
    private val estimator = DriveSignalEstimator()
    private val sim = PreviewSimulator()

    private val _preview = MutableStateFlow<CabinSoundPreview?>(null)
    /** null = deneme kapalı. */
    val preview: StateFlow<CabinSoundPreview?> = _preview.asStateFlow()

    @Volatile private var throttle = 0f
    @Volatile private var brake = 0f
    private var started = false

    fun start() {
        if (started) return
        started = true
        scope.launch {
            combine(settings.enabled, _preview) { on, pv -> on || pv != null }
                .distinctUntilChanged()
                .collectLatest { active -> if (active) runLoop() else stopEngine() }
        }
    }

    /** P'de deneme: izin yoksa false döner. */
    fun startPreview(): Boolean {
        if (!previewAllowed(vehicle.value)) return false
        throttle = 0f; brake = 0f
        sim.reset()
        _preview.value = CabinSoundPreview()
        return true
    }

    fun setPedals(throttle: Float, brake: Float) {
        this.throttle = throttle.coerceIn(0f, 1f)
        this.brake = brake.coerceIn(0f, 1f)
    }

    fun stopPreview() {
        throttle = 0f; brake = 0f
        _preview.value = null
    }

    fun previewAllowed(state: VehicleState): Boolean =
        CabinSoundPolicy.previewAllowed(DriveSignalEstimator.trustedGear(state), state.displaySpeedKmh, SafetyOverride.allLocksOff)

    private fun stopEngine() {
        estimator.reset()
        // Motor hiç oluşturulmadıysa oluşturma.
        if (engineCreated) engine.shutdown()
    }

    private var engineCreated = false

    private suspend fun runLoop() {
        var lastState: VehicleState? = null
        var lastTick = SystemClock.elapsedRealtime()
        var env = AudioEnvironment()
        var envAt = 0L
        engineCreated = true
        try {
            while (currentCoroutineContext().isActive) {
                val now = SystemClock.elapsedRealtime()
                val dt = (now - lastTick) / 1000f
                lastTick = now
                val st = vehicle.value
                if (st !== lastState) {
                    estimator.sample(now, st.displaySpeedKmh, DriveSignalEstimator.verifiedPowerKw(st))
                    lastState = st
                }
                if (now - envAt >= ENV_POLL_MS) { env = probe.read(); envAt = now }

                val previewOn = _preview.value != null
                if (previewOn && !previewAllowed(st)) stopPreview() // P'den çıkıldı: deneme biter
                val inPreview = _preview.value != null
                val signal = if (inPreview) {
                    val s = sim.step(dt, throttle, brake)
                    // UI aynı anda kapatmış olabilir: null'u ezme.
                    _preview.update { cur -> cur?.let { CabinSoundPreview(throttle, brake, s.speedKmh, s.load) } }
                    s
                } else estimator.at(now)

                val gear = DriveSignalEstimator.trustedGear(st)
                val g = CabinSoundPolicy.gain(
                    enabled = settings.enabled.value,
                    volume = settings.volume.value,
                    onlyWhileDriving = settings.onlyWhileDriving.value,
                    driving = CabinSoundPolicy.isDriving(gear, st.displaySpeedKmh),
                    preview = inPreview,
                    mediaMode = settings.mediaMode.value,
                    env = env,
                )
                // Algısal ses düzeyi: kaydırıcı doğrusal, genlik karesel.
                engine.update(settings.pack.value, signal.speedNorm, signal.load, g * g)
                // Ses çalarken tempo sabit (işitsel akıcılık); boştayken arka plan/ısınmada seyrekleşir.
                delay(if (g > 0f || inPreview) ACTIVE_TICK_MS else com.bivaydi.premium.core.vehicle.perf.RuntimePace.scaled(IDLE_TICK_MS))
            }
        } finally {
            // collectLatest iptal ettiğinde sessizce kıs; iş parçacığı kısa süre sonra kendini kapatır.
            engine.update(settings.pack.value, 0f, 0f, 0f)
        }
    }

    private companion object {
        const val ACTIVE_TICK_MS = 50L
        const val IDLE_TICK_MS = 400L
        const val ENV_POLL_MS = 1_000L
    }
}
