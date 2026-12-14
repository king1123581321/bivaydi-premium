package com.bivaydi.premium.core.vehicle.model

enum class Gear { P, R, N, D, UNKNOWN }

enum class TurnSignal { NONE, LEFT, RIGHT }

/**
 * Gerçek sinyal durumu (dörtlü dahil). [VehicleState.turnSignal] bunu `null` = bilinmiyor ile taşır.
 * Eski [TurnSignal] alanı (asistan / Nöbetçi simülasyonu) geriye dönük uyumluluk için korunur.
 */
enum class TurnSignalState { NONE, LEFT, RIGHT, HAZARD }

/** CarPropertyManager'dan (salt okunur) gelebilen alanlar; hangisinin gerçekten oradan geldiğini işaretler. */
enum class CarPropertyField { SPEED, GEAR, TURN_SIGNAL, STEERING }

/**
 * Verinin nereden geldiği. UI, MOCK verisini her zaman "DEMO" olarak işaretler.
 * BYD_AUTO: BYD'nin kendi çerçeve API'si `android.hardware.bydauto.*` (yansıma, salt okunur; [com.bivaydi.premium.core.vehicle.data.BydAutoSource]).
 */
enum class DataSourceKind { MOCK, ADB_BRIDGE, OVERDRIVE, BYD_AUTO }

/** Kapı durumları (true = açık). Okunamayan kapı null; tahmin yok. */
data class DoorStates(
    val frontLeft: Boolean? = null,
    val frontRight: Boolean? = null,
    val rearLeft: Boolean? = null,
    val rearRight: Boolean? = null,
    val trunk: Boolean? = null,
    val hood: Boolean? = null,
) {
    private val all: List<Boolean?> get() = listOf(frontLeft, frontRight, rearLeft, rearRight, trunk, hood)
    /** En az biri açıksa true; hepsi bilinip kapalıysa false; aksi hâlde null. */
    val anyOpen: Boolean? get() = when {
        all.any { it == true } -> true
        all.all { it == false } -> false
        else -> null
    }
    val hasAny: Boolean get() = all.any { it != null }
}

data class Tire(val pressureKpa: Float, val temperatureC: Float?) {
    val pressureBar: Float get() = pressureKpa / 100f
    val isLow: Boolean get() = pressureKpa < 220f
    val isHigh: Boolean get() = pressureKpa > 300f
}

data class TireSet(val frontLeft: Tire, val frontRight: Tire, val rearLeft: Tire, val rearRight: Tire) {
    fun all(): List<Pair<String, Tire>> =
        listOf("Ön Sol" to frontLeft, "Ön Sağ" to frontRight, "Arka Sol" to rearLeft, "Arka Sağ" to rearRight)
}

/**
 * OEM katmanından okunan anlık değerler. OEM'in vermediği her alan `null`'dır;
 * UI null alanı "—" olarak gösterir, asla tahmin etmez.
 */
data class VehicleSnapshot(
    val source: DataSourceKind,
    val oemSpeedKmh: Float?,
    val gear: Gear,
    val socPercent: Float?,
    val sohPercent: Float?,
    val hvVoltage: Float?,
    val lv12Voltage: Float?,
    val powerKw: Float?,
    val rangeKm: Float?,
    val tires: TireSet?,
    val turnSignal: TurnSignal,
    val timestampMs: Long,
    val rawReadings: Map<String, String> = emptyMap(),
    /** Bataryanın kullanılabilir toplam kapasitesi (kWh), yalnızca gerçek kaynaktan (OverDrive `battery.usableKwh`). */
    val usableKwh: Float? = null,
    /**
     * Aracın kendi kör nokta radarı (OverDrive `blindSpot.left/right`): true = araç o tarafta taşıt bildiriyor.
     * null = kaynak bu bilgiyi vermiyor (MOCK/ADB ya da OverDrive bloğu yok). Yalnız okunur.
     */
    val blindSpotLeft: Boolean? = null,
    val blindSpotRight: Boolean? = null,
    /** Sinyal (dörtlü dahil); null = kaynak bilmiyor. Şimdilik yalnız CarPropertyManager doldurur. */
    val turnSignalState: TurnSignalState? = null,
    /** Direksiyon açısı (derece, VHAL `PERF_STEERING_ANGLE`); null = bilinmiyor. */
    val steeringAngleDeg: Float? = null,
    /** Bu anlık görüntüde değeri CarPropertyManager'ın GERÇEK okumasından gelen alanlar. */
    val carPropertyFields: Set<CarPropertyField> = emptySet(),
    /** Son başarılı CarProperty okumasının duvar saati (ms); yoksa null. */
    val carPropertyAtMs: Long? = null,
    /** Dış sıcaklık (°C); yalnız gerçek kaynaktan (BYDAuto gösterge cihazı). null = bilinmiyor. */
    val outsideTempC: Float? = null,
    /** Kapı / bagaj / kaput durumu (salt okunur); null = kaynak vermiyor. */
    val doors: DoorStates? = null,
    /** Kapı kilidi (sürücü kapısı): true = kilitli; null = bilinmiyor. */
    val locked: Boolean? = null,
    /** Bu anlık görüntüde değeri BYDAuto'nun GERÇEK okumasından (birincil kaynak başkayken) gelen alanlar. */
    val bydAutoFields: Set<CarPropertyField> = emptySet(),
)

/** Gerçek `LocationManager` örneği. */
data class GpsSample(
    val latitude: Double,
    val longitude: Double,
    val speedKmh: Float,
    val bearing: Float,
    val accuracyM: Float,
    val timeMs: Long,
    val elapsedRealtimeMs: Long,
    val speedFromDoppler: Boolean,
    /** GPS rakımı (m, WGS84 elipsoidi; deniz seviyesinden ±40 m sapabilir). Konum vermiyorsa null. */
    val altitudeM: Double? = null,
    /** [bearing] konumdan gerçekten geldi mi (`Location.hasBearing`). false ise 0f anlamsızdır. */
    val hasBearing: Boolean = true,
)

data class VehicleState(
    val snapshot: VehicleSnapshot,
    val gps: GpsSample?,
    val gpsFixAgeMs: Long?,
) {
    val isDemo: Boolean get() = snapshot.source == DataSourceKind.MOCK

    /**
     * Gerçek sinyal durumu: Sol / Sağ / Yok / Dörtlü; null = bilinmiyor.
     * Demo kaynakta yalnız CarPropertyManager'dan gerçekten okunduysa dolu (simülasyon burada görünmez).
     */
    val turnSignal: TurnSignalState?
        get() = snapshot.turnSignalState?.takeIf { !isDemo || CarPropertyField.TURN_SIGNAL in snapshot.carPropertyFields }

    /** Ekranda gösterilen hız: önce gerçek GPS, yoksa (doğrulanmış kaynaktan) OEM hızı. */
    val displaySpeedKmh: Float
        get() = gps?.takeIf { (gpsFixAgeMs ?: Long.MAX_VALUE) < 5_000 }?.speedKmh
            ?: snapshot.oemSpeedKmh?.takeIf { !isDemo || CarPropertyField.SPEED in snapshot.carPropertyFields }
            ?: 0f
}

data class TelemetryPoint(
    val timeMs: Long,
    val speedKmh: Float,
    val powerKw: Float?,
    val socPercent: Float?,
)

data class TripStats(
    val distanceKm: Double = 0.0,
    val energyKwh: Double = 0.0,
    val regenKwh: Double = 0.0,
    val startedAtMs: Long = System.currentTimeMillis(),
)
