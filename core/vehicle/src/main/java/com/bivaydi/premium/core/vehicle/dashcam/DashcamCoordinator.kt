package com.bivaydi.premium.core.vehicle.dashcam

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.bivaydi.premium.core.vehicle.camera.CameraRepository
import com.bivaydi.premium.core.vehicle.camera.CameraRotationStore
import com.bivaydi.premium.core.vehicle.camera.DashcamLoopController
import com.bivaydi.premium.core.vehicle.camera.DashcamState
import com.bivaydi.premium.core.vehicle.camera.FrameAnalyzer
import com.bivaydi.premium.core.vehicle.model.CarPropertyField
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.core.vehicle.sentry.SentryRepository
import com.bivaydi.premium.core.vehicle.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.sqrt

/**
 * Nöbetçi algılayıcısı (feature:navigation/vision'daki cihaz üstü YZ). core modülü vision'a bağlı olmadığı için arayüz.
 */
interface SentryDetectorPort {
    /** YZ motoruna kaynak olarak bağlan; kapatınca ayrılır. */
    fun attach(): AutoCloseable

    /**
     * Başsız oturuma verilecek analiz alıcısı. Her işlenmiş karede [onResult] (analiz iş parçacığında) çağrılır.
     * [rotationFor] kamera başına saat yönü dönüş (ekrandaki AR ile aynı).
     */
    fun analyzer(rotationFor: (String) -> Int, onResult: (cameraId: String, timeMs: Long, detections: List<SentryDetection>) -> Unit): FrameAnalyzer

    /** Son analiz edilen karenin dik JPEG'i (en çok [maxWidth] px); yoksa null. */
    fun latestJpeg(maxWidth: Int, quality: Int): ByteArray?

    /** Tanılama satırı ("YZ: hazır · CPU · 140 ms" gibi). */
    fun statusText(): String
}

/** Olay bildirimi: araç ekranı bildirimi + (açıksa) CarLink üzerinden telefona meta veri ve küçük JPEG. */
interface SentryNotifier {
    fun onEvent(event: DashEvent, smallJpeg: ByteArray?, notifyPhone: Boolean)
}

/** Ekranda gösterilen anlık nöbetçi uyarısı. */
data class SentryAlert(val event: DashEvent, val shownAtMs: Long)

data class DashcamStatus(
    val parked: Boolean = false,
    val gearTrusted: Boolean = false,
    val recordingWanted: Boolean = false,
    val sentry: SentryGateResult = SentryGateResult(SentryActivity.OFF, "Nöbetçi kapalı"),
    val activeCameraId: String? = null,
    val cameraText: String = "",
    val visionText: String = "",
    val lastBrake: BrakeEvent? = null,
    val sessionNote: String? = null,
)

/**
 * Dashcam + Nöbetçi beyni (uygulama ölçeğinde tek örnek). Saf kurallar [RecordModePolicy], [SentryGate],
 * [SentryTriggerFilter], [HardBrakeDetector], [ClipProtection], [LoopStoragePlanner]'dadır; bu sınıf yalnız bağlar:
 *
 *  - Kayıt modu (sürüşte/parkta/her zaman) + park algısı → paylaşılan [DashcamLoopController]'da ekransız oturum.
 *    Ekrandaki bir görünüm (AR, Kokpit) kamerayı alırsa [DashcamLoopController.forceRecord] sayesinde o oturum da
 *    kaydeder; görünüm kapanınca ekransız oturum yeniden açılır.
 *  - Sert fren (hız düşüşü / ivmeölçer) → o anki klip (+öncesi/sonrası) korunur, olay listesine yazılır.
 *  - [DashcamActions] (dock/widget/otomasyon) → elle işaret, kayıt aç/kapat.
 *  - Nöbetçi: park + kurulu + güvenli yer dışında + batarya uygun → seçili kamera(lar)da YUV analiz + kayıt;
 *    yeni kişi/hayvan/araç → klip koruma + anlık görüntü + ekran uyarısı + bildirim (CarLink açıksa telefona).
 * Araca hiçbir komut gönderilmez.
 */
class DashcamCoordinator(
    context: Context,
    private val scope: CoroutineScope,
    private val vehicle: StateFlow<VehicleState>,
    private val appSettings: AppSettings,
    val settings: DashcamSettings,
    val store: DashcamClipStore,
    private val dashcam: DashcamLoopController,
    private val cameras: CameraRepository,
    private val sentry: SentryRepository,
    private val detector: SentryDetectorPort?,
    private val notifier: SentryNotifier?,
    /** AR'nin seçtiği kamera (varsayılan birincil). */
    private val arCameraId: () -> String? = { null },
) {
    private val app = context.applicationContext
    private val rotations = CameraRotationStore(app)
    private val token = Any()
    private val parkedDetector = ParkedDetector()
    private val brake = HardBrakeDetector()
    private val filter = SentryTriggerFilter()
    private val cycle = CameraCycle()
    private val brakeSensor = LinearAccelMonitor(app) { now, mag -> onAccel(now, mag) }

    private val _status = MutableStateFlow(DashcamStatus())
    val status: StateFlow<DashcamStatus> = _status.asStateFlow()

    private val _alert = MutableStateFlow<SentryAlert?>(null)
    val alert: StateFlow<SentryAlert?> = _alert.asStateFlow()

    val events get() = store.events
    val storage get() = store.storage

    private data class SessionPlan(val cameraId: String, val record: Boolean, val analyze: Boolean)
    @Volatile private var activePlan: SessionPlan? = null
    @Volatile private var recordingWanted = false
    private var aiHandle: AutoCloseable? = null
    private var analyzer: FrameAnalyzer? = null
    private var armedSinceMs: Long? = null
    private var retryAtMs = 0L
    private var failures = 0
    private var loop: Job? = null
    @Volatile private var cameraCache: List<com.bivaydi.premium.core.vehicle.camera.CameraInfo> = emptyList()
    @Volatile private var cameraCacheAt = Long.MIN_VALUE / 2

    /** Camera2 listesi (30 sn önbellek; her saniye karakteristik okumayalım). */
    private fun cameraList(): List<com.bivaydi.premium.core.vehicle.camera.CameraInfo> {
        val now = SystemClock.elapsedRealtime()
        if (now - cameraCacheAt > 30_000L || cameraCache.isEmpty() && now - cameraCacheAt > 5_000L) {
            cameraCache = cameras.cameras()
            cameraCacheAt = now
        }
        return cameraCache
    }

    fun start() {
        if (loop != null) return
        dashcam.clipSink = store
        dashcam.forceRecord = { id -> recordingWanted && id == primaryCamera() }
        scope.launch(Dispatchers.IO) { runCatching { store.refreshStats() } }
        scope.launch {
            DashcamActions.requests.collect { r ->
                when (r) {
                    is DashcamActions.Request.Mark -> mark(DashEventKind.MANUAL, r.note.ifBlank { "Kaynak: ${r.source}" })
                    is DashcamActions.Request.SetRecording -> settings.setEnabled(r.on)
                }
            }
        }
        scope.launch {
            sentry.detector.events.collect { e ->
                mark(DashEventKind.IMPACT, "Darbe ≈%.1f m/s² (şiddet %.1f×)".format(e.magnitude, e.severity))
            }
        }
        scope.launch { settings.brakeSensitivity.collect { v -> synchronized(brake) { brake.applySensitivity(v) } } }
        scope.launch { settings.sentryLabels.collect { v -> synchronized(filter) { filter.enabled = v } } }
        loop = scope.launch(Dispatchers.Default) {
            while (isActive) {
                runCatching { tick() }.onFailure { Log.w(TAG, "Dashcam döngüsü hatası", it) }
                delay(1_000L)
            }
        }
    }

    /** Uyarıyı kapat (ekrandaki "Tamam"). */
    fun dismissAlert() { _alert.value = null }

    // ------------------------------------------------------------------ ana döngü

    private fun tick() {
        val s = vehicle.value
        val nowWall = System.currentTimeMillis()
        val now = SystemClock.elapsedRealtime()
        val gearTrusted = !s.isDemo || CarPropertyField.GEAR in s.snapshot.carPropertyFields
        val speed = knownSpeedKmh(s)
        val parked = parkedDetector.update(now, s.snapshot.gear, gearTrusted, speed)
        if (speed != null) synchronized(brake) { brake.onSpeed(now, speed) }?.let { onBrake(it) }

        store.quotaBytes = settings.quotaGb.value.toLong() * 1024 * 1024 * 1024
        dashcam.bitRate = ClipSizing.bitRateFor(1280, 720, hevc = false)
        dashcam.segmentBytes = ClipSizing.segmentBytes(settings.clipLength.value, dashcam.bitRate)

        val wantRecord = RecordModePolicy.shouldRecord(settings.enabled.value, settings.mode.value, parked)

        // ---- nöbetçi kapısı
        val armed = sentry.armed.value
        if (armed && armedSinceMs == null) { armedSinceMs = nowWall; synchronized(filter) { filter.reset(now) }; synchronized(cycle) { cycle.reset() } }
        if (!armed) armedSinceMs = null
        val available = cameraList().map { it.id }
        val selected = selectedCameras(available)
        val socVerified = !s.isDemo && s.snapshot.socPercent != null
        val battery = BatteryGuard.evaluate(
            s.snapshot.socPercent, socVerified, settings.socThreshold.value.toFloat(), armedSinceMs, nowWall,
            settings.unverifiedMaxHours.value * 3_600_000L,
        )
        val gate = SentryGate.evaluate(
            SentryGateInput(
                armed = armed, parked = parked,
                location = s.gps?.takeIf { (s.gpsFixAgeMs ?: Long.MAX_VALUE) < 10 * 60_000L }?.let { GeoPoint(it.latitude, it.longitude) },
                safePlaces = safePlaces(), safeRadiusM = settings.safeRadiusM.value.toDouble(),
                battery = battery, hasCamera = selected.isNotEmpty(),
            ),
        )
        val visionOn = gate.watching && settings.sentryVision.value && detector != null

        // ---- oturum planı
        val plan = when {
            visionOn -> synchronized(cycle) { cycle.current(selected, now) }?.let { SessionPlan(it, record = true, analyze = true) }
            wantRecord -> selected.firstOrNull()?.let { SessionPlan(it, record = true, analyze = false) }
            else -> null
        }
        recordingWanted = wantRecord || visionOn
        // Sürüşte sert fren sensörü yalnız kayıt varken.
        if (wantRecord && !parked && settings.autoProtectHardBrake.value) brakeSensor.start() else brakeSensor.stop()
        val note = applyPlan(plan, now)

        _status.value = DashcamStatus(
            parked = parked, gearTrusted = gearTrusted, recordingWanted = recordingWanted, sentry = gate,
            activeCameraId = plan?.cameraId,
            cameraText = CameraSetPolicy.describe(settings.cameras.value.ifEmpty { selected.take(1) }, available, concurrentSets()),
            visionText = if (visionOn) detector?.statusText().orEmpty() else "",
            lastBrake = _status.value.lastBrake, sessionNote = note,
        )
        // Ekrandaki uyarı 60 sn sonra kendiliğinden kalkar.
        _alert.value?.let { if (nowWall - it.shownAtMs > 60_000L) _alert.value = null }
    }

    /** Planı uygular; kamera başka ekrandaysa beklenir. Dönen: kullanıcıya gösterilecek kısa durum notu. */
    private fun applyPlan(plan: SessionPlan?, now: Long): String? {
        val st = dashcam.state.value
        val ours = dashcam.isOwnedBy(token)
        if (plan == null) {
            if (ours) { dashcam.stopIfOwner(token); activePlan = null }
            setVision(false)
            return null
        }
        setVision(plan.analyze)
        if (!ours) {
            activePlan = null
            val free = st is DashcamState.Idle || st is DashcamState.Error
            if (!free) return when (st) {
                is DashcamState.Recording -> "Kamera ekrandaki görünümde; kayıt orada sürüyor"
                else -> "Kamera ekrandaki görünümde (bırakınca kayıt sürer)"
            }
        } else {
            if (st is DashcamState.Error) {
                // Bizim oturum düştü: geri çekilmeli yeniden dene.
                if (activePlan != null) {
                    failures++
                    retryAtMs = now + minOf(60_000L, 5_000L * failures)
                    activePlan = null
                    Log.i(TAG, "Ekransız oturum hatası: ${st.message}")
                }
                if (now < retryAtMs) return "Kamera hatası: ${st.message} · yeniden denenecek"
            } else if (activePlan == plan && st !is DashcamState.Idle) {
                failures = 0
                return null
            }
        }
        if (now < retryAtMs) return "Kamera yeniden denenecek"
        activePlan = plan
        dashcam.orientationOverride = null
        dashcam.startHeadless(plan.cameraId, plan.record, preferHevc = false, by = token, analyzer = if (plan.analyze) analyzer else null)
        return null
    }

    private fun setVision(on: Boolean) {
        val d = detector ?: return
        if (on && aiHandle == null) {
            aiHandle = runCatching { d.attach() }.getOrNull()
            analyzer = d.analyzer({ id -> rotationOf(id) }) { cam, t, dets -> onDetections(cam, t, dets) }
        } else if (!on && aiHandle != null) {
            runCatching { aiHandle?.close() }
            aiHandle = null
            analyzer = null
        }
    }

    // ------------------------------------------------------------------ olaylar

    private fun onDetections(cameraId: String, @Suppress("UNUSED_PARAMETER") timeMs: Long, dets: List<SentryDetection>) {
        val now = SystemClock.elapsedRealtime()
        val triggers = synchronized(filter) { filter.feed(now, dets) }
        if (triggers.isEmpty()) return
        synchronized(cycle) { cycle.onTrigger(now) }
        val labels = triggers.map { it.detection.label }.toSet()
        val best = triggers.maxByOrNull { it.detection.score }!!
        scope.launch(Dispatchers.IO) {
            val wall = System.currentTimeMillis()
            val clips = store.protectAround(wall, dashcam.currentClip(), settings.clipLength.value.seconds * 1000L)
            val full = detector?.latestJpeg(1280, 85)
            val snapshot = full?.let { store.saveSnapshot(it, wall, cameraId) }
            val e = DashEvent(
                id = UUID.randomUUID().toString().take(12), timeMs = wall, kind = DashEventKind.SENTRY, labels = labels,
                cameraId = cameraId, clipIds = clips, snapshot = snapshot, score = best.detection.score,
                note = labels.joinToString(" · ") { it.label } + " algılandı",
            )
            store.addEvent(e)
            _alert.value = SentryAlert(e, wall)
            runCatching { notifier?.onEvent(e, detector?.latestJpeg(480, 60), settings.notifyPhone.value) }
        }
    }

    private fun onBrake(b: BrakeEvent) {
        _status.value = _status.value.copy(lastBrake = b)
        if (!settings.autoProtectHardBrake.value) return
        mark(DashEventKind.HARD_BRAKE, "≈%.1f m/s² · %.0f km/sa'dan (%s)".format(b.decelMs2, b.fromKmh, b.source))
    }

    private fun onAccel(now: Long, mag: Float) {
        synchronized(brake) { brake.onAccel(now, mag) }?.let { onBrake(it) }
    }

    /** Elle/otomatik işaret: o anki klibi (+öncesi/sonrası) korur ve olay ekler. Kayıt yoksa olay yine yazılır. */
    private fun mark(kind: DashEventKind, note: String) {
        scope.launch(Dispatchers.IO) {
            val wall = System.currentTimeMillis()
            val current = dashcam.currentClip()
            val clips = if (current != null) store.protectAround(wall, current, settings.clipLength.value.seconds * 1000L) else emptyList()
            store.addEvent(
                DashEvent(
                    id = UUID.randomUUID().toString().take(12), timeMs = wall, kind = kind,
                    cameraId = current?.cameraId, clipIds = clips,
                    note = if (current == null) "$note · o an kayıt yoktu" else note,
                ),
            )
        }
    }

    // ------------------------------------------------------------------ yardımcılar

    private fun knownSpeedKmh(s: VehicleState): Float? =
        s.gps?.takeIf { (s.gpsFixAgeMs ?: Long.MAX_VALUE) < 5_000 }?.speedKmh
            ?: s.snapshot.oemSpeedKmh?.takeIf { !s.isDemo || CarPropertyField.SPEED in s.snapshot.carPropertyFields }

    private fun primaryCamera(): String? = selectedCameras(cameraList().map { it.id }).firstOrNull()

    private fun selectedCameras(available: List<String>): List<String> {
        val chosen = settings.cameras.value.filter { it in available }
        if (chosen.isNotEmpty()) return chosen
        val ar = arCameraId()?.takeIf { it in available }
        return listOfNotNull(ar ?: available.firstOrNull())
    }

    private fun safePlaces(): List<SafePlace> = buildList {
        if (settings.safeAtHome.value) GeoPoint.parse(appSettings.homePlace.value)?.let { add(SafePlace("Ev", it)) }
        if (settings.safeAtWork.value) GeoPoint.parse(appSettings.workPlace.value)?.let { add(SafePlace("İş", it)) }
    }

    private fun rotationOf(id: String): Int {
        val so = cameraList().firstOrNull { it.id == id }?.sensorOrientation ?: 0
        return rotations.get(id, so)
    }

    private fun concurrentSets(): List<Set<String>> = if (Build.VERSION.SDK_INT >= 30) runCatching {
        app.getSystemService(android.hardware.camera2.CameraManager::class.java)?.concurrentCameraIds?.map { it.toSet() }.orEmpty()
    }.getOrDefault(emptyList()) else emptyList()

    companion object { private const val TAG = "DashcamCoordinator" }
}

/** Doğrusal ivme (yerçekimsiz) büyüklüğü; yalnız sürüşte kayıt varken dinlenir. */
private class LinearAccelMonitor(context: Context, private val onSample: (Long, Float) -> Unit) : SensorEventListener {
    private val sm = runCatching { context.getSystemService(SensorManager::class.java) }.getOrNull()
    private val sensor: Sensor? = sm?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    @Volatile private var running = false

    fun start() {
        if (running || sensor == null) return
        running = runCatching { sm?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME) == true }.getOrDefault(false)
    }

    fun stop() {
        if (!running) return
        running = false
        runCatching { sm?.unregisterListener(this) }
    }

    override fun onSensorChanged(e: SensorEvent) {
        val x = e.values[0]; val y = e.values[1]; val z = e.values[2]
        onSample(SystemClock.elapsedRealtime(), sqrt(x * x + y * y + z * z))
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
