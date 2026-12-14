package com.bivaydi.premium.core.vehicle

import android.os.SystemClock
import com.bivaydi.premium.core.vehicle.data.AdbBridgeDataSource
import com.bivaydi.premium.core.vehicle.data.BydAutoReading
import com.bivaydi.premium.core.vehicle.data.BydAutoSource
import com.bivaydi.premium.core.vehicle.data.CarPropertyReading
import com.bivaydi.premium.core.vehicle.data.CarPropertySource
import com.bivaydi.premium.core.vehicle.data.MockVehicleDataSource
import com.bivaydi.premium.core.vehicle.data.OverDriveDataSource
import com.bivaydi.premium.core.vehicle.data.VehicleDataSource
import com.bivaydi.premium.core.vehicle.data.VehicleSourceMerge
import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import com.bivaydi.premium.core.vehicle.model.GpsSample
import com.bivaydi.premium.core.vehicle.model.TelemetryPoint
import com.bivaydi.premium.core.vehicle.model.TripStats
import com.bivaydi.premium.core.vehicle.model.VehicleSnapshot
import com.bivaydi.premium.core.vehicle.model.VehicleState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * OEM kaynağı (OverDrive > BYDAuto > ADB köprüsü > demo) + BYDAuto ve CarPropertyManager okumaları (salt okunur; alan
 * bazında OverDrive > BYDAuto > CarProperty > ADB > demo — [VehicleSourceMerge]) + gerçek GPS'i tek bir [VehicleState]'te birleştirir.
 * Ayrıca grafikler için son 10 dakikalık geçmişi ve yolculuk enerji/mesafe toplamını tutar.
 */
class VehicleTelemetryRepository(
    private val scope: CoroutineScope,
    private val gps: GpsTelemetryTracker,
    val mock: MockVehicleDataSource = MockVehicleDataSource(),
    private val adb: AdbBridgeDataSource = AdbBridgeDataSource(),
    private val overDrive: OverDriveDataSource = OverDriveDataSource(),
    /** Son ~300 km gerçek tüketim (kalıcı). Varsayılan: GPS izleyicisinin Context'iyle SharedPreferences. */
    val consumption: ConsumptionTracker = ConsumptionTracker(SharedPreferencesKeyValueStore(gps.context.applicationContext)),
    /** Android Automotive CarPropertyManager (yalnız okuma; DiLink AAOS değilse tanılamada "yok" görünür). */
    val carProperty: CarPropertySource = CarPropertySource(gps.context.applicationContext),
    /** BYD çerçeve API'si `android.hardware.bydauto.*` (yansıma, yalnız okuma; sınıf yoksa sessizce "yok"). */
    val bydAuto: BydAutoSource = BydAutoSource(gps.context.applicationContext),
) {
    private val _state = MutableStateFlow(VehicleState(mock.snapshotAt(0), null, null))
    val state: StateFlow<VehicleState> = _state.asStateFlow()

    private val _activeSource = MutableStateFlow(DataSourceKind.MOCK)
    val activeSource: StateFlow<DataSourceKind> = _activeSource.asStateFlow()

    private val _history = MutableStateFlow<List<TelemetryPoint>>(emptyList())
    val history: StateFlow<List<TelemetryPoint>> = _history.asStateFlow()

    private val _trip = MutableStateFlow(TripStats())
    val trip: StateFlow<TripStats> = _trip.asStateFlow()

    private val _gpsSamples = MutableStateFlow<GpsSample?>(null)
    /** Her GPS örneği (0–100 kronometresi gibi yüksek frekans ihtiyaçları için). */
    val gpsSamples: StateFlow<GpsSample?> = _gpsSamples.asStateFlow()

    private val _personalRangeKm = MutableStateFlow<Double?>(null)
    /**
     * Kişisel menzil (km): kalan enerji (usableKwh × SoC) / son ~300 km ortalama tüketim.
     * Demo kaynakta, eksik veride ya da 20 km'den az gerçek sürüşte `null` — UI "—" göstermeli.
     */
    val personalRangeKm: StateFlow<Double?> = _personalRangeKm.asStateFlow()

    private var vehicleJob: Job? = null
    private var carPropertyJob: Job? = null
    private var bydAutoJob: Job? = null
    @Volatile private var lastBydReading: BydAutoReading? = null
    @Volatile private var lastPrimary: VehicleSnapshot = _state.value.snapshot
    @Volatile private var lastCarReading: CarPropertyReading? = null
    private var gpsJob: Job? = null
    private var tickerJob: Job? = null
    private var lastIntegrationMs = 0L

    fun start() {
        if (vehicleJob == null) {
            vehicleJob = scope.launch {
                // Öncelik: OverDrive (gerçek araç verisi) > BYDAuto > ADB köprüsü > demo.
                // Demo ya da BYDAuto'dayken 30 sn'de bir daha yüksek öncelikli kaynak yeniden aranır (OverDrive açılıştan
                // geç başlayabilir); OverDrive akışı art arda hatada, BYDAuto akışı veri bayatlayınca biter.
                while (isActive) {
                    val source: VehicleDataSource = when {
                        overDrive.isAvailable() -> overDrive
                        bydAuto.isAvailable() -> bydAuto
                        adb.isAvailable() -> adb
                        else -> mock
                    }
                    _activeSource.value = source.kind
                    if (source === mock || source === bydAuto) {
                        withTimeoutOrNull(30_000) { source.snapshots().collect { snap -> onSnapshot(snap) } }
                    } else {
                        source.snapshots().collect { snap -> onSnapshot(snap) }
                    }
                }
            }
        }
        if (carPropertyJob == null) restartCarProperty()
        if (bydAutoJob == null) restartBydAuto()
        if (tickerJob == null) {
            // GPS fix yaşını güncel tutmak için.
            tickerJob = scope.launch {
                while (true) {
                    delay(1_000)
                    _state.update { it.copy(gpsFixAgeMs = fixAge(it.gps)) }
                }
            }
        }
        restartGps()
    }

    /**
     * CarPropertyManager okuma döngüsü (yalnız okuma): okunabilir özellik varsa ~4 Hz (sinyal için);
     * yoksa 60 sn'de bir yeniden denenir. İzin verildikten sonra da çağrılır.
     */
    fun restartCarProperty() {
        carPropertyJob?.cancel()
        carPropertyJob = scope.launch {
            while (isActive) {
                carProperty.readings().collect { r ->
                    lastCarReading = r
                    publishMerged()
                }
                lastCarReading = null
                publishMerged()
                delay(if (carProperty.probe.value.anyReadable) 5_000L else 60_000L)
            }
        }
    }

    /**
     * BYDAuto okuma döngüsü (yalnız okuma): okunabilir cihaz varsa ~2 Hz; yoksa 60 sn'de bir yeniden denenir.
     * ADB ile izin verildikten sonra da çağrılır ([resetProbe] true → sınıf/örnek önbelleği sıfırlanır).
     */
    fun restartBydAuto(resetProbe: Boolean = false) {
        bydAutoJob?.cancel()
        bydAutoJob = scope.launch {
            if (resetProbe) runCatching { bydAuto.probeNow(reset = true) }
            while (isActive) {
                runCatching {
                    bydAuto.readings().collect { r ->
                        lastBydReading = r
                        publishMerged()
                    }
                }
                lastBydReading = null
                publishMerged()
                delay(if (bydAuto.probe.value.anyReadable) 5_000L else 60_000L)
            }
        }
    }

    /** İzin verildikten sonra çağrılır. */
    fun restartGps() {
        gpsJob?.cancel()
        gpsJob = scope.launch {
            gps.samples().collect { sample ->
                _gpsSamples.value = sample
                _state.update { it.copy(gps = sample, gpsFixAgeMs = fixAge(sample)) }
                integrate(sample.speedKmh.toDouble(), _state.value.snapshot.powerKw?.toDouble(), fromGps = true)
            }
        }
    }

    fun resetTrip() {
        _trip.value = TripStats()
        lastIntegrationMs = 0L
    }

    /** Son birincil anlık görüntüyü son CarProperty okumasıyla yeniden birleştirir (sinyal 2 sn beklemesin). */
    private fun publishMerged() {
        val merged = VehicleSourceMerge.merge(lastPrimary, lastBydReading, lastCarReading, System.currentTimeMillis())
        _state.update { it.copy(snapshot = merged) }
    }

    private fun onSnapshot(primary: VehicleSnapshot) {
        lastPrimary = primary
        val snap = VehicleSourceMerge.merge(primary, lastBydReading, lastCarReading, System.currentTimeMillis())
        _state.update { it.copy(snapshot = snap, gpsFixAgeMs = fixAge(it.gps)) }
        val s = _state.value
        val point = TelemetryPoint(snap.timestampMs, s.displaySpeedKmh, snap.powerKw, snap.socPercent)
        _history.update { (it + point).takeLast(600) }
        if (s.gps == null) integrate(s.displaySpeedKmh.toDouble(), snap.powerKw?.toDouble(), fromGps = false)
        updatePersonalRange()
    }

    private fun updatePersonalRange() {
        val s = _state.value
        _personalRangeKm.value = ConsumptionTracker.personalRangeKm(
            isDemo = s.isDemo,
            usableKwh = s.snapshot.usableKwh,
            socPercent = s.snapshot.socPercent,
            avgKwhPerKm = consumption.avgKwhPerKm(),
        )
    }

    private fun integrate(speedKmh: Double, powerKw: Double?, fromGps: Boolean) {
        val now = SystemClock.elapsedRealtime()
        val prev = lastIntegrationMs
        lastIntegrationMs = now
        if (prev == 0L) return
        val dt = (now - prev).coerceAtMost(5_000)
        val d = TelemetryCalculator.distanceKm(speedKmh, dt)
        val energy = powerKw?.let { TelemetryCalculator.energyKwh(it, dt) }
        // Kişisel tüketim yalnızca gerçek (MOCK olmayan) kaynakta ve GPS mesafesiyle birikir
        // (GPS yokken hız 0 sayılır; enerji mesafesiz birikip ortalamayı şişirmesin).
        if (fromGps && consumption.add(_state.value.snapshot.source, d, energy)) updatePersonalRange()
        _trip.update { t ->
            val e = energy ?: 0.0
            t.copy(
                distanceKm = t.distanceKm + d,
                energyKwh = t.energyKwh + e.coerceAtLeast(0.0),
                regenKwh = t.regenKwh + (-e).coerceAtLeast(0.0),
            )
        }
    }

    private fun fixAge(sample: GpsSample?): Long? =
        sample?.let { SystemClock.elapsedRealtime() - it.elapsedRealtimeMs }
}
