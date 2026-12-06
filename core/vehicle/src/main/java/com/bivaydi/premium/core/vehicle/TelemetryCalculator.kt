package com.bivaydi.premium.core.vehicle

import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import com.bivaydi.premium.core.vehicle.model.Gear
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

object TelemetryCalculator {
    /** BYD Seal büyük batarya (82,5 kWh) — varsayım; ayarlardan değiştirilebilir. */
    const val SEAL_USABLE_CAPACITY_KWH = 82.5
    private const val EARTH_RADIUS_M = 6_371_000.0

    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * EARTH_RADIUS_M * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    /** İki konumdan hız (Doppler hızı yoksa). */
    fun speedKmhFromPositions(
        lat1: Double, lon1: Double, t1Ms: Long,
        lat2: Double, lon2: Double, t2Ms: Long,
    ): Float? {
        val dt = (t2Ms - t1Ms) / 1000.0
        if (dt <= 0.2) return null
        return (haversineMeters(lat1, lon1, lat2, lon2) / dt * 3.6).toFloat()
    }

    fun energyKwh(powerKw: Double, dtMs: Long): Double = powerKw * dtMs / 3_600_000.0

    fun distanceKm(speedKmh: Double, dtMs: Long): Double = speedKmh * dtMs / 3_600_000.0

    fun consumptionKwhPer100Km(energyKwh: Double, distanceKm: Double): Double? =
        if (distanceKm < 0.1) null else energyKwh / distanceKm * 100.0

    fun estimatedRangeKm(socPercent: Double, capacityKwh: Double, consumptionKwhPer100: Double): Double {
        if (consumptionKwhPer100 <= 0.0) return 0.0
        return (socPercent.coerceIn(0.0, 100.0) / 100.0) * capacityKwh / consumptionKwhPer100 * 100.0
    }

    /** Aynı mesafeyi içten yanmalı araçla gitmeye göre tasarruf (para birimi kullanıcının girdiği). */
    fun savingsVsIce(
        distanceKm: Double,
        energyKwh: Double,
        electricityPricePerKwh: Double,
        iceLitersPer100Km: Double,
        fuelPricePerLiter: Double,
    ): Double {
        val iceCost = distanceKm / 100.0 * iceLitersPer100Km * fuelPricePerLiter
        val evCost = energyKwh * electricityPricePerKwh
        return iceCost - evCost
    }

    /** PCM16 tampondan dBFS (0 = tam ölçek, sessizlik → -120). */
    fun dbfs(samples: ShortArray, count: Int): Double {
        if (count <= 0) return -120.0
        var sum = 0.0
        for (i in 0 until count) {
            val s = samples[i].toDouble()
            sum += s * s
        }
        val rms = sqrt(sum / count)
        if (rms <= 0.0) return -120.0
        return max(-120.0, 20.0 * log10(rms / 32768.0))
    }
}

/**
 * GPS hızıyla 0→hedef km/s kronometresi.
 * Durumlar: IDLE → (dur) ARMED → (kalkış) RUNNING → (hedef) FINISHED. Hız 1 km/s altına düşerse ARMED'e döner.
 * Bitiş zamanı son iki örnek arasında doğrusal enterpolasyonla bulunur.
 */
class AccelerationTimer(
    private val targetKmh: Float = 100f,
    private val stopThresholdKmh: Float = 1.5f,
    private val launchThresholdKmh: Float = 3f,
) {
    enum class Phase { IDLE, ARMED, RUNNING, FINISHED }

    var phase: Phase = Phase.IDLE
        private set
    var resultMs: Long? = null
        private set

    private var startMs = 0L
    private var lastMs = -1L
    private var lastSpeed = 0f

    fun reset() {
        phase = Phase.IDLE; resultMs = null; startMs = 0; lastMs = -1; lastSpeed = 0f
    }

    fun elapsedMs(nowMs: Long): Long = when (phase) {
        Phase.RUNNING -> nowMs - startMs
        Phase.FINISHED -> resultMs ?: 0
        else -> 0
    }

    /** Yeni örnek; yarış biterse süreyi (ms) döner. */
    fun feed(timeMs: Long, speedKmh: Float): Long? {
        var finished: Long? = null
        when (phase) {
            Phase.IDLE -> if (speedKmh <= stopThresholdKmh) phase = Phase.ARMED
            Phase.ARMED -> if (speedKmh >= launchThresholdKmh) {
                // Kalkış anını son "duruk" örnekle bu örnek arasında tahmin et.
                startMs = if (lastMs >= 0 && speedKmh > lastSpeed) {
                    val frac = ((stopThresholdKmh - lastSpeed) / (speedKmh - lastSpeed)).coerceIn(0f, 1f)
                    lastMs + ((timeMs - lastMs) * frac).toLong()
                } else timeMs
                phase = Phase.RUNNING
            }
            Phase.RUNNING -> when {
                speedKmh >= targetKmh -> {
                    val frac = if (speedKmh > lastSpeed) ((targetKmh - lastSpeed) / (speedKmh - lastSpeed)).coerceIn(0f, 1f) else 1f
                    val endMs = lastMs + ((timeMs - lastMs) * frac).toLong()
                    resultMs = endMs - startMs
                    phase = Phase.FINISHED
                    finished = resultMs
                }
                speedKmh < stopThresholdKmh -> phase = Phase.ARMED
            }
            Phase.FINISHED -> Unit
        }
        lastMs = timeMs
        lastSpeed = speedKmh
        return finished
    }
}

/**
 * Video oynatma kuralı (BÖLÜM 2/1). Muhafazakârdır:
 *  - MOCK kaynaklı vitese ASLA güvenilmez (UNKNOWN sayılır).
 *  - Doğrulanmış vites P değilse → yasak.
 *  - Taze GPS hızı eşiğin üstündeyse → yasak (vites P dese bile).
 *  - Vites bilinmiyorsa → yalnızca taze GPS fix'i durağanlık gösteriyorsa izin.
 */
object DrivingSafetyPolicy {
    const val PARKED_MAX_SPEED_KMH = 5f
    const val MAX_FIX_AGE_MS = 5_000L

    fun isVideoAllowed(
        source: DataSourceKind,
        gear: Gear,
        oemSpeedKmh: Float?,
        gpsSpeedKmh: Float?,
        gpsFixAgeMs: Long?,
    ): Boolean {
        if (SafetyOverride.allLocksOff) return true
        val trustedGear = if (source == DataSourceKind.MOCK) Gear.UNKNOWN else gear
        if (trustedGear != Gear.UNKNOWN && trustedGear != Gear.P) return false
        if (source != DataSourceKind.MOCK && oemSpeedKmh != null && oemSpeedKmh > PARKED_MAX_SPEED_KMH) return false
        val freshGps = gpsSpeedKmh != null && gpsFixAgeMs != null && gpsFixAgeMs <= MAX_FIX_AGE_MS
        if (freshGps && gpsSpeedKmh!! > PARKED_MAX_SPEED_KMH) return false
        if (trustedGear == Gear.P) return true
        return freshGps
    }
}
