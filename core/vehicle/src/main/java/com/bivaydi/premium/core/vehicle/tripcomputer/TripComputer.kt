package com.bivaydi.premium.core.vehicle.tripcomputer

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import com.bivaydi.premium.core.vehicle.KeyValueStore
import com.bivaydi.premium.core.vehicle.SharedPreferencesKeyValueStore
import com.bivaydi.premium.core.vehicle.VehicleTelemetryRepository
import com.bivaydi.premium.core.vehicle.model.CarPropertyField
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.GpsSample
import com.bivaydi.premium.core.vehicle.model.VehicleState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 0–100 ölçerin ekran durumu. */
data class LaunchUi(
    val phase: LaunchMeter.Phase = LaunchMeter.Phase.OFF,
    val autoArmed: Boolean = false,
    val lastRun: LaunchRun? = null,
)

/** Süren yolculuğun sürüş puanı (widget'lar okuyabilir). */
data class DriveScoreUi(
    val active: Boolean = false,
    val distanceKm: Double = 0.0,
    val hardBrakes: Int = 0,
    val hardAccels: Int = 0,
    val hardCorners: Int = 0,
) {
    val score: Int? get() = DrivingScore.score(distanceKm, hardBrakes, hardAccels, hardCorners)
    val tip: String get() = DrivingScore.tip(score, hardBrakes, hardAccels, hardCorners)
}

/** Süren şarj (yalnız doğrulanmış kaynakta dolu). */
data class ChargeNowUi(val charging: Boolean = false, val kw: Double = 0.0, val addedKwh: Double = 0.0)

/**
 * Yol bilgisayarı: 0–100, sürüş puanı, eğim, yolculuk günlüğü, şarj oturumları, mobil veri.
 * Tümü salt okunur; araca hiçbir komut gönderilmez. Doğrulanmamış OEM verisi (güç, SoC, vites) demo iken
 * hiçbir hesaba girmez. Widget'lar için her çıktı basit bir [StateFlow]'dur.
 */
class TripComputer(
    context: Context,
    private val scope: CoroutineScope,
    private val vehicle: VehicleTelemetryRepository,
    private val store: KeyValueStore = SharedPreferencesKeyValueStore(context.applicationContext, "bivaydi_tripcomputer"),
) {
    private val app = context.applicationContext
    private val lock = Any()

    private val launchMeter = LaunchMeter()
    private val launchStore = LaunchHistoryStore(store)
    private val detector = DrivingEventDetector()
    private val gradeEstimator = GradeEstimator()
    private val recorder = TripRecorder()
    private val tripStore = TripLogStore(store)
    private val chargeDetector = ChargeSessionDetector()
    private val chargeStore = ChargeLogStore(store)
    val dataReader = MobileDataUsageReader(app, store)

    private val _launch = MutableStateFlow(LaunchUi())
    val launch: StateFlow<LaunchUi> = _launch.asStateFlow()
    private val _launchHistory = MutableStateFlow<List<LaunchRun>>(emptyList())
    val launchHistory: StateFlow<List<LaunchRun>> = _launchHistory.asStateFlow()
    private val _drive = MutableStateFlow(DriveScoreUi())
    val drive: StateFlow<DriveScoreUi> = _drive.asStateFlow()
    private val _grade = MutableStateFlow<GradeReading?>(null)
    /** Eğim; güvenilmiyorsa null (UI göstermez). */
    val grade: StateFlow<GradeReading?> = _grade.asStateFlow()
    private val _trips = MutableStateFlow<List<TripRecord>>(emptyList())
    val trips: StateFlow<List<TripRecord>> = _trips.asStateFlow()
    private val _charges = MutableStateFlow<List<ChargeSession>>(emptyList())
    val charges: StateFlow<List<ChargeSession>> = _charges.asStateFlow()
    private val _chargeNow = MutableStateFlow(ChargeNowUi())
    val chargeNow: StateFlow<ChargeNowUi> = _chargeNow.asStateFlow()
    private val _data = MutableStateFlow<MobileDataState>(MobileDataState.Unknown)
    val dataUsage: StateFlow<MobileDataState> = _data.asStateFlow()

    // ---- G kuvveti ölçer ----
    private val gCal = GForceCalibrator(store)
    private val gPeakTracker = GPeakTracker()
    private val gTrailBuf = GTrail()
    private var gLastPublishMs = 0L
    private val _gNow = MutableStateFlow<GSample?>(null)
    /** Anlık g (en çok 30 Hz). Kalibrasyon yokken yalnız [GSample.totalG] dolu. */
    val gNow: StateFlow<GSample?> = _gNow.asStateFlow()
    private val _gTrail = MutableStateFlow<List<GSample>>(emptyList())
    /** Son ~3 sn (G-G diyagramı izi). */
    val gTrail: StateFlow<List<GSample>> = _gTrail.asStateFlow()
    private val _gPeaks = MutableStateFlow(GPeaks())
    val gPeaks: StateFlow<GPeaks> = _gPeaks.asStateFlow()
    private val _gCalibrated = MutableStateFlow(gCal.calibrated)
    val gCalibrated: StateFlow<Boolean> = _gCalibrated.asStateFlow()
    private val _gCalProgress = MutableStateFlow(gCal.progress)
    /** Kalibrasyon ilerlemesi 0..1. */
    val gCalProgress: StateFlow<Double> = _gCalProgress.asStateFlow()

    fun resetGPeaks() = synchronized(lock) { gPeakTracker.reset(); _gPeaks.value = gPeakTracker.peaks }
    fun recalibrateG() = synchronized(lock) {
        gCal.recalibrate(); _gCalibrated.value = false; _gCalProgress.value = 0.0
    }

    private fun onGSample(s: GSample) {
        gPeakTracker.feed(s.longG, s.latG)
        recorder.noteG(s.longG, s.latG)
        if (s.timeMs - gLastPublishMs < 33L && s.timeMs >= gLastPublishMs) return  // ≤ 30 Hz
        gLastPublishMs = s.timeMs
        _gNow.value = s
        _gTrail.value = gTrailBuf.add(s)
        _gPeaks.value = gPeakTracker.peaks
        // Cihaz yerinden oynarsa kalibrasyon içeride düşer; akışa yansıt.
        _gCalibrated.value = gCal.calibrated
    }

    private val _hasBarometer = MutableStateFlow(false)
    val hasBarometer: StateFlow<Boolean> = _hasBarometer.asStateFlow()

    private var jobs: List<Job> = emptyList()
    private var lastGps: GpsSample? = null
    private var lastStateSpeedMs = 0L
    @Volatile private var pressureHpa: Double? = null
    @Volatile private var pressureAtMs = 0L
    private val sensorManager: SensorManager? = runCatching { app.getSystemService(SensorManager::class.java) }.getOrNull()
    private val gravity = DoubleArray(3)
    private var haveGravitySensor = false

    fun start() {
        if (jobs.isNotEmpty()) return
        scope.launch {
            val l = launchStore.load(); val t = tripStore.load(); val c = chargeStore.load()
            _launchHistory.value = l; _trips.value = t; _charges.value = c
        }
        registerSensors()
        jobs = listOf(
            scope.launch { vehicle.gpsSamples.collect { g -> if (g != null) onGps(g) } },
            scope.launch { vehicle.state.collect { s -> onState(s) } },
            scope.launch { while (isActive) { refreshDataUsage(); delay(com.bivaydi.premium.core.vehicle.perf.RuntimePace.scaled(60_000L)) } },
        )
    }

    fun stop() {
        jobs.forEach { it.cancel() }; jobs = emptyList()
        runCatching { sensorManager?.unregisterListener(sensorListener) }
        synchronized(lock) { recorder.finish()?.let { saveTrip(it) } }
    }

    // ---- 0–100 ----
    fun armLaunch() = synchronized(lock) { launchMeter.arm(SystemClock.elapsedRealtime()); publishLaunch() }
    fun disarmLaunch() = synchronized(lock) { launchMeter.disarm(); publishLaunch() }
    fun launchElapsedMs(): Long = synchronized(lock) { launchMeter.elapsedMs(SystemClock.elapsedRealtime()) }
    fun clearLaunchHistory() { launchStore.clear(); _launchHistory.value = emptyList() }

    // ---- Yolculuk / şarj ----
    fun deleteTrip(startMs: Long) { _trips.value = tripStore.delete(startMs) }
    fun clearTrips() { tripStore.clear(); _trips.value = emptyList() }

    // ---- Mobil veri ----
    fun refreshDataUsage() { _data.value = runCatching { dataReader.read() }.getOrElse { MobileDataState.Unavailable("Okunamadı") } }
    fun setDataQuota(quotaBytes: Long?, resetDay: Int) {
        dataReader.quotaBytes = quotaBytes; dataReader.resetDay = resetDay
        refreshDataUsage()
    }

    private fun trustedGear(s: VehicleState): Gear? {
        val g = s.snapshot.gear
        val trusted = !s.isDemo || CarPropertyField.GEAR in s.snapshot.carPropertyFields
        return if (trusted && g != Gear.UNKNOWN) g else null
    }

    private fun gpsFresh(s: VehicleState) = s.gps != null && (s.gpsFixAgeMs ?: Long.MAX_VALUE) < 5_000

    private fun onGps(g: GpsSample) = synchronized(lock) {
        val prev = lastGps
        lastGps = g
        if (prev != null && g.elapsedRealtimeMs <= prev.elapsedRealtimeMs) return@synchronized
        val s = vehicle.state.value
        val speed = g.speedKmh.toDouble()
        val dtMs = if (prev == null) 0L else (g.elapsedRealtimeMs - prev.elapsedRealtimeMs).coerceIn(0L, 5_000L)

        launchMeter.feed(g.elapsedRealtimeMs, g.speedKmh, if (g.speedFromDoppler) SpeedSource.GPS_DOPPLER else SpeedSource.GPS_POSITION)
            ?.let { run -> _launchHistory.value = launchStore.add(run.copy(atMs = System.currentTimeMillis())) }
        publishLaunch()

        val bearing = g.bearing.toDouble().takeIf { g.hasBearing && speed >= 5.0 }
        detector.feed(g.elapsedRealtimeMs, speed, bearing).forEach { e -> recorder.addEvent(e.type) }
        if (gCal.onGpsAccel(detector.lastLongitudinal, detector.lastLateral, speed)) _gCalibrated.value = true
        _gCalProgress.value = gCal.progress
        // İvmeölçer yoksa ya da susmuşsa GPS yedeği.
        val accelAt = gCal.lastAccelTimeMs
        if (accelAt == null || g.elapsedRealtimeMs - accelAt > 1_000L) {
            GForceCalibrator.fromGps(g.elapsedRealtimeMs, detector.lastLongitudinal, detector.lastLateral)?.let { onGSample(it) }
        }

        val distKm = speed * dtMs / 3_600_000.0
        val pressure = pressureHpa?.takeIf { SystemClock.elapsedRealtime() - pressureAtMs < 5_000 }
        _grade.value = gradeEstimator.feed(
            deltaDistM = if (speed >= 8.0) distKm * 1000.0 else 0.0,
            gpsAltM = g.altitudeM,
            gpsAccuracyM = g.accuracyM.toDouble().takeIf { it > 0 },
            pressureHpa = pressure,
        )

        feedRecorder(s, speed, distKm, g.latitude, g.longitude, dtMs)
    }

    private fun onState(s: VehicleState) = synchronized(lock) {
        val nowEl = SystemClock.elapsedRealtime()
        launchMeter.onGear(s.snapshot.gear, trustedGear(s) != null, nowEl)
        // Doğrulanmış OEM hızı varken GPS yoksa 0–100 araç hızıyla da çalışır.
        val oemTrusted = !s.isDemo || CarPropertyField.SPEED in s.snapshot.carPropertyFields
        val oem = s.snapshot.oemSpeedKmh?.takeIf { oemTrusted }
        if (!gpsFresh(s) && oem != null) {
            launchMeter.feed(nowEl, oem, SpeedSource.VEHICLE)
                ?.let { run -> _launchHistory.value = launchStore.add(run.copy(atMs = System.currentTimeMillis())) }
            val dt = if (lastStateSpeedMs == 0L) 0L else (nowEl - lastStateSpeedMs).coerceIn(0L, 5_000L)
            lastStateSpeedMs = nowEl
            detector.feed(nowEl, oem.toDouble(), null).forEach { e -> recorder.addEvent(e.type) }
            feedRecorder(s, oem.toDouble(), oem * dt / 3_600_000.0, null, null, dt)
        } else {
            lastStateSpeedMs = 0L
            // Vites P'ye geçince yolculuğu hemen kapat.
            if (trustedGear(s) == Gear.P && recorder.active) feedRecorder(s, 0.0, 0.0, null, null, 0L)
        }
        publishLaunch()

        val soc = s.snapshot.socPercent?.takeIf { !s.isDemo }
        chargeDetector.feed(System.currentTimeMillis(), s.isDemo, s.snapshot.powerKw?.toDouble(), s.displaySpeedKmh.toDouble(), soc)
            ?.let { _charges.value = chargeStore.add(it) }
        _chargeNow.value = ChargeNowUi(chargeDetector.charging, chargeDetector.currentKw, chargeDetector.currentKwh)
    }

    private fun feedRecorder(s: VehicleState, speed: Double, distKm: Double, lat: Double?, lon: Double?, dtMs: Long) {
        val power = s.snapshot.powerKw?.takeIf { !s.isDemo }?.toDouble()
        val energy = power?.let { it * dtMs / 3_600_000.0 }
        val soc = s.snapshot.socPercent?.takeIf { !s.isDemo }
        recorder.feed(System.currentTimeMillis(), speed, distKm, lat, lon, trustedGear(s), energy, soc)?.let { saveTrip(it) }
        _drive.value = DriveScoreUi(
            active = recorder.active,
            distanceKm = recorder.distanceKm,
            hardBrakes = recorder.eventCount(DrivingEventType.HARD_BRAKE),
            hardAccels = recorder.eventCount(DrivingEventType.HARD_ACCEL),
            hardCorners = recorder.eventCount(DrivingEventType.HARD_CORNER),
        )
    }

    private fun saveTrip(t: TripRecord) {
        _trips.value = tripStore.add(t)
        detector.reset()
    }

    private fun publishLaunch() {
        _launch.value = LaunchUi(launchMeter.phase, launchMeter.autoArmed, launchMeter.lastRun ?: _launchHistory.value.firstOrNull())
    }

    // ---- Sensörler (yalnız okuma) ----
    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            val tMs = e.timestamp / 1_000_000L
            when (e.sensor.type) {
                Sensor.TYPE_PRESSURE -> { pressureHpa = e.values[0].toDouble(); pressureAtMs = SystemClock.elapsedRealtime() }
                Sensor.TYPE_GRAVITY -> for (i in 0..2) gravity[i] = e.values[i].toDouble()
                Sensor.TYPE_LINEAR_ACCELERATION -> if (haveGravitySensor) {
                    val h = DrivingEventDetector.horizontalMagnitude(
                        e.values[0].toDouble(), e.values[1].toDouble(), e.values[2].toDouble(), gravity[0], gravity[1], gravity[2],
                    )
                    synchronized(lock) { detector.feedAccelerometer(tMs, h) }
                }
                Sensor.TYPE_ACCELEROMETER -> {
                    synchronized(lock) {
                        gCal.feedAccel(tMs, Vec3(e.values[0].toDouble(), e.values[1].toDouble(), e.values[2].toDouble()))?.let { onGSample(it) }
                    }
                    if (!haveGravitySensor) accelForDetector(e, tMs)
                }
            }
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

        /** Yerçekimi sensörü yoksa sert olay onayı için: yerçekimini alçak geçiren süzgeçle ayır. */
        private fun accelForDetector(e: SensorEvent, tMs: Long) {
            val a = 0.95
            for (i in 0..2) gravity[i] = a * gravity[i] + (1 - a) * e.values[i]
            val h = DrivingEventDetector.horizontalMagnitude(
                e.values[0] - gravity[0], e.values[1] - gravity[1], e.values[2] - gravity[2], gravity[0], gravity[1], gravity[2],
            )
            synchronized(lock) { detector.feedAccelerometer(tMs, h) }
        }
    }

    private fun registerSensors() {
        val sm = sensorManager ?: return
        val delay = SensorManager.SENSOR_DELAY_UI
        sm.getDefaultSensor(Sensor.TYPE_PRESSURE)?.let {
            _hasBarometer.value = runCatching { sm.registerListener(sensorListener, it, delay) }.getOrDefault(false)
        }
        val grav = sm.getDefaultSensor(Sensor.TYPE_GRAVITY)
        val lin = sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        if (grav != null && lin != null) {
            haveGravitySensor = runCatching {
                sm.registerListener(sensorListener, grav, delay) && sm.registerListener(sensorListener, lin, delay)
            }.getOrDefault(false)
        }
        // Ham ivmeölçer her zaman (G kuvveti ölçer; ~50 Hz, arayüz 30 Hz ile sınırlı).
        sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
            runCatching { sm.registerListener(sensorListener, it, SensorManager.SENSOR_DELAY_GAME) }
        }
    }
}
