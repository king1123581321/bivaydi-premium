package com.bivaydi.premium.core.vehicle.camera.surround

import android.content.Context
import android.graphics.SurfaceTexture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Ekranda gösterilen kaynak ve (simülasyondaysa) nedeni. */
data class SurroundSourceInfo(val kind: SurroundSourceKind, val reason: String? = null)

/**
 * 360° ekranının beyni: kaynak seçimi (Camera2 / simülasyon), keşif, eşleme, kalibrasyon kalıcılığı,
 * GL görünümü yaşam döngüsü. UI iş parçacığını asla bloklamaz (keşif Dispatchers.IO'da, Camera2 kendi
 * iş parçacığında, GL kendi iş parçacığında). Yalnız OKUMA: araca hiçbir komut gönderilmez.
 */
class SurroundController(context: Context) {
    private val app = context.applicationContext
    val store = SurroundStore(app)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val prober = SurroundProber(app)
    private val bodyStab = BodyMotionStabilizer(app)

    private val _calibration = MutableStateFlow(store.loadCalibration())
    val calibration: StateFlow<SurroundCalibration> = _calibration.asStateFlow()

    private val _assignment = MutableStateFlow(store.loadAssignment())
    val assignment: StateFlow<Map<SurroundPosition, CameraRef>> = _assignment.asStateFlow()

    private val _probe = MutableStateFlow<SurroundProbe?>(null)
    val probe: StateFlow<SurroundProbe?> = _probe.asStateFlow()
    private val _probing = MutableStateFlow(false)
    val probing: StateFlow<Boolean> = _probing.asStateFlow()

    private val _source = MutableStateFlow(SurroundSourceInfo(SurroundSourceKind.SIMULATION, "Başlatılıyor"))
    val source: StateFlow<SurroundSourceInfo> = _source.asStateFlow()
    private val _feeds = MutableStateFlow<Map<SurroundPosition, FeedStatus>>(emptyMap())
    val feeds: StateFlow<Map<SurroundPosition, FeedStatus>> = _feeds.asStateFlow()

    private val _gyro = MutableStateFlow(store.gyroStabilization)
    val gyroEnabled: StateFlow<Boolean> = _gyro.asStateFlow()
    val gyroAvailable: Boolean get() = bodyStab.available
    private val _forceSim = MutableStateFlow(store.forceSimulation)
    val forceSimulation: StateFlow<Boolean> = _forceSim.asStateFlow()
    private val _simDrop = MutableStateFlow<SurroundPosition?>(null)
    val simDrop: StateFlow<SurroundPosition?> = _simDrop.asStateFlow()
    private val _preset = MutableStateFlow(SurroundPreset.BIRDS_EYE)
    val preset: StateFlow<SurroundPreset> = _preset.asStateFlow()

    val renderer = SurroundRenderer(_calibration.value)
    val stats: StateFlow<SurroundRenderStats> get() = renderer.stats

    private val lock = Any()
    private var current: SurroundCameraSource? = null
    private var targets: Map<SurroundPosition, SurfaceTexture>? = null
    private var view: SurroundGlView? = null
    @Volatile private var active = false
    private var feedJob: Job? = null
    private var released = false

    /** Son Camera2 başarısızlığının özeti (tanılama için). */
    @Volatile var lastCameraFailure: String? = null
        private set

    init {
        renderer.onTargetsReady = { t ->
            synchronized(lock) {
                targets = t
                if (active) current?.start(t)
            }
        }
        scope.launch {
            // Yörünge sürüklenince hazır ayar "Serbest"e döner: UI'ya yansıt.
            renderer.stats.collect {
                val p = renderer.orbit.preset
                if (p != _preset.value) { _preset.value = p; renderer.split = p == SurroundPreset.REAR || p == SurroundPreset.FRONT }
            }
        }
        runProbe(openTest = false)
        switchTo(chooseSource())
    }

    // ------------------------------------------------------------------ görünüm yaşam döngüsü
    fun createView(context: Context): SurroundGlView = SurroundGlView(context, renderer).also { synchronized(lock) { view = it } }

    /** Etkinlik/ekran ön plana geldi. */
    fun resume() {
        // Not: GLSurfaceView.onResume/onPause GL iş parçacığını BEKLER; GL iş parçacığı da [lock] alabilir
        // (onTargetsReady). Kilitlenmeyi önlemek için bu çağrılar kilit DIŞINDA yapılır.
        val v = synchronized(lock) {
            if (released) return
            active = true
            targets?.let { current?.start(it) }
            view
        }
        v?.onResume()
        if (_gyro.value) { bodyStab.start(); renderer.body = bodyStab }
    }

    /** Arka plana gitti: kameralar HEMEN bırakılır (sistem/BYD uygulamaları kullanabilsin). */
    fun pause() {
        val v = synchronized(lock) {
            active = false
            current?.stop()
            // GL bağlamı duraklatmada yok edilir; dönüşte yeni yüzeyler gelir.
            targets = null
            view
        }
        v?.onPause()
        bodyStab.stop(); renderer.body = null
    }

    fun onViewDisposed(v: SurroundGlView) {
        pause()
        synchronized(lock) { if (view === v) view = null }
    }

    fun release() {
        pause()
        synchronized(lock) {
            released = true
            current?.release(); current = null
            view = null
        }
        scope.cancel()
        renderer.release()
    }

    // ------------------------------------------------------------------ kaynak
    private fun chooseSource(): Pair<SurroundCameraSource, SurroundSourceInfo> {
        val asg = _assignment.value
        return when {
            _forceSim.value -> SimulatedSurroundSource() to SurroundSourceInfo(SurroundSourceKind.SIMULATION, "Simülasyon elle seçildi")
            asg.isEmpty() -> SimulatedSurroundSource() to
                SurroundSourceInfo(SurroundSourceKind.SIMULATION, "Kamera eşlemesi yapılmadı (Kameralar sekmesi)")
            else -> {
                val sets = _probe.value?.concurrentSets?.map { it.toSet() }.orEmpty()
                Camera2SurroundSource(app, asg, sets, maxOpen = 4) to SurroundSourceInfo(SurroundSourceKind.CAMERA2)
            }
        }
    }

    private fun switchTo(pair: Pair<SurroundCameraSource, SurroundSourceInfo>) {
        val (src, info) = pair
        synchronized(lock) {
            if (released) { src.release(); return }
            current?.let { it.stop(); it.release() }
            current = src
            if (src is SimulatedSurroundSource) src.droppedPosition = _simDrop.value
            _source.value = info
            renderer.useSensorTimestamps = src.timestampsComparable
            feedJob?.cancel()
            feedJob = scope.launch { watchFeeds(src) }
            // Yeni kaynak, yeni yüzeylere yazsın (eski üretici bağlantısı kopmadan aynı yüzeye bağlanamaz).
            val v = view
            if (v != null && active && targets != null) v.queueEvent { renderer.recreateTargets() }
        }
    }

    private suspend fun watchFeeds(src: SurroundCameraSource) {
        var failedSince = 0L
        src.feeds.collect { f ->
            _feeds.value = f
            f.forEach { (p, s) -> if (s.aspect > 0f) renderer.setAspect(p, s.aspect) }
            if (src.kind == SurroundSourceKind.CAMERA2) {
                val assigned = f.filterValues { it.health != FeedHealth.NOT_ASSIGNED }
                val allFailed = assigned.isNotEmpty() && assigned.values.all { it.health == FeedHealth.FAILED }
                if (allFailed) {
                    if (failedSince == 0L) failedSince = System.currentTimeMillis()
                    delay(300) // ardışık hataları topla
                    val reason = assigned.entries.joinToString(" · ") { "${it.key.label}: ${it.value.message}" }
                    synchronized(lock) { if (current !== src) return@collect }
                    lastCameraFailure = reason
                    switchTo(SimulatedSurroundSource() to SurroundSourceInfo(SurroundSourceKind.SIMULATION, "Araç kameraları erişilemiyor — $reason"))
                } else failedSince = 0L
            }
        }
    }

    fun retryCameras() {
        setForceSimulation(false)
    }

    fun setForceSimulation(on: Boolean) {
        store.forceSimulation = on
        _forceSim.value = on
        switchTo(chooseSource())
    }

    fun setSimulationDrop(p: SurroundPosition?) {
        _simDrop.value = p
        synchronized(lock) { (current as? SimulatedSurroundSource)?.droppedPosition = p }
    }

    fun setAssignment(p: SurroundPosition, ref: CameraRef?) {
        store.saveAssignment(p, ref)
        _assignment.value = _assignment.value.toMutableMap().also { if (ref == null) it.remove(p) else it[p] = ref }
        switchTo(chooseSource())
    }

    /** Keşif. [openTest] = her kimliği tek tek açıp kapatır (canlı akış bu sürede durdurulur). */
    fun runProbe(openTest: Boolean) {
        if (_probing.value) return
        _probing.value = true
        scope.launch(Dispatchers.IO) {
            try {
                if (openTest) {
                    synchronized(lock) { current?.stop() }
                    delay(400)
                }
                _probe.value = prober.probe(openTest)
            } finally {
                _probing.value = false
                if (openTest) switchTo(chooseSource())
            }
        }
    }

    // ------------------------------------------------------------------ kalibrasyon / görünüm
    fun updateCalibration(cal: SurroundCalibration, persist: Boolean = false) {
        _calibration.value = cal
        renderer.calibration = cal
        if (persist) store.saveCalibration(cal)
    }

    fun commitCalibration() = store.saveCalibration(_calibration.value)

    fun resetCalibration() {
        store.resetCalibration()
        updateCalibration(SurroundCalibration.defaults())
    }

    fun setGyro(on: Boolean) {
        store.gyroStabilization = on
        _gyro.value = on
        if (on && active) { bodyStab.start(); renderer.body = bodyStab } else { bodyStab.stop(); renderer.body = null }
    }

    fun setPreset(p: SurroundPreset) {
        renderer.orbit.setPreset(p)
        renderer.split = p == SurroundPreset.REAR || p == SurroundPreset.FRONT
        _preset.value = p
    }

    fun setVehicle(speedKmh: Float, dark: Boolean) {
        renderer.speedKmh = speedKmh
        renderer.dark = dark
    }
}
