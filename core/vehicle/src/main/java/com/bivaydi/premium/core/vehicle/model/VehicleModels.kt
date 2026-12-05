package com.bivaydi.premium.core.vehicle.model

enum class Gear { P, R, N, D, UNKNOWN }

enum class TurnSignal { NONE, LEFT, RIGHT }

/** Verinin nereden geldiği. UI, MOCK verisini her zaman "DEMO" olarak işaretler. */
enum class DataSourceKind { MOCK, ADB_BRIDGE, OVERDRIVE }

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

    /** Ekranda gösterilen hız: önce gerçek GPS, yoksa (doğrulanmış kaynaktan) OEM hızı. */
    val displaySpeedKmh: Float
        get() = gps?.takeIf { (gpsFixAgeMs ?: Long.MAX_VALUE) < 5_000 }?.speedKmh
            ?: snapshot.oemSpeedKmh?.takeIf { !isDemo }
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
