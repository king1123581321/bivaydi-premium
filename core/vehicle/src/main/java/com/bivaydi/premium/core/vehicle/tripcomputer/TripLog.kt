package com.bivaydi.premium.core.vehicle.tripcomputer

import com.bivaydi.premium.core.vehicle.KeyValueStore
import com.bivaydi.premium.core.vehicle.model.Gear
import org.json.JSONArray
import org.json.JSONObject

/** Kaydedilmiş bir yolculuk. Enerji alanları yalnız doğrulanmış (demo olmayan, güç bilinen) veriyle doludur. */
data class TripRecord(
    val startMs: Long,
    val endMs: Long,
    val distanceKm: Double,
    /** Araç hareket hâlindeyken geçen süre (ms). */
    val movingMs: Long,
    val maxSpeedKmh: Double,
    val startLat: Double?,
    val startLon: Double?,
    val endLat: Double?,
    val endLon: Double?,
    val hardBrakes: Int,
    val hardAccels: Int,
    val hardCorners: Int,
    /** Net enerji (kWh, rejen düşülmüş); doğrulanmış veri yetersizse null. */
    val energyKwh: Double?,
    val regenKwh: Double?,
    val startSoc: Float?,
    val endSoc: Float?,
    /** Yolculuktaki tepe g'ler (pozitif); ölçülmediyse null. */
    val peakBrakeG: Double? = null,
    val peakAccelG: Double? = null,
    val peakLateralG: Double? = null,
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0)
    /** Ortalama hız: mesafe / toplam süre (km/s). */
    val avgSpeedKmh: Double? get() = if (durationMs < 60_000) null else distanceKm / (durationMs / 3_600_000.0)
    val consumptionKwhPer100: Double? get() = energyKwh?.takeIf { distanceKm >= 1.0 }?.let { it / distanceKm * 100.0 }
    val score: Int? get() = DrivingScore.score(distanceKm, hardBrakes, hardAccels, hardCorners)
    val tip: String get() = DrivingScore.tip(score, hardBrakes, hardAccels, hardCorners)
}

/**
 * Yolculuk sınırlarını bulan ve toplamları tutan saf durum makinesi.
 * - Başlangıç: hız ≥ [startSpeedKmh].
 * - Bitiş: doğrulanmış vites P ya da [idleEndMs] boyunca duruş (vites bilinmiyorsa). Bitiş zamanı son hareket anıdır.
 * - [minKm]'den kısa yolculuk kaydedilmez (park manevrası).
 * - Enerji yalnız doğrulanmış dilimlerden; doğrulanmış mesafe toplamın %90'ından azsa tüketim null.
 */
class TripRecorder(
    private val startSpeedKmh: Double = 5.0,
    private val stoppedKmh: Double = 2.0,
    private val idleEndMs: Long = 5 * 60_000L,
    private val minKm: Double = 0.3,
    private val verifiedShare: Double = 0.9,
) {
    var active: Boolean = false
        private set

    private var startMs = 0L
    private var lastMovingMs = 0L
    private var lastMs = 0L
    private var distKm = 0.0
    private var verifiedKm = 0.0
    private var netKwh = 0.0
    private var regenKwh = 0.0
    private var movingMs = 0L
    private var maxKmh = 0.0
    private var startLat: Double? = null
    private var startLon: Double? = null
    private var endLat: Double? = null
    private var endLon: Double? = null
    private var startSoc: Float? = null
    private var endSoc: Float? = null
    private val events = IntArray(DrivingEventType.values().size)
    private val gPeaks = GPeakTracker()
    private var gSeen = false

    val distanceKm: Double get() = distKm
    val currentStartMs: Long? get() = if (active) startMs else null
    fun eventCount(type: DrivingEventType): Int = events[type.ordinal]

    fun addEvent(type: DrivingEventType) { if (active) events[type.ordinal]++ }

    /** Kalibre g örneği (boyuna/yanal); yalnız yolculuk sürerken tepe değerlere girer. */
    fun noteG(longG: Double?, latG: Double?) {
        if (!active || (longG == null && latG == null)) return
        gPeaks.feed(longG, latG); gSeen = true
    }

    /**
     * Bir örnek. [distanceDeltaKm] son örnekten bu yana mesafe, [energyDeltaKwh] aynı dilimin net enerjisi
     * (doğrulanmamışsa null), [soc] yalnız doğrulanmış kaynaktan. Biten yolculuğu döner.
     */
    fun feed(
        timeMs: Long,
        speedKmh: Double,
        distanceDeltaKm: Double,
        lat: Double?,
        lon: Double?,
        gear: Gear?,
        energyDeltaKwh: Double?,
        soc: Float?,
    ): TripRecord? {
        val dt = if (lastMs == 0L) 0L else (timeMs - lastMs).coerceIn(0L, 5_000L)
        lastMs = timeMs
        if (!active) {
            if (speedKmh >= startSpeedKmh && gear != Gear.P) {
                active = true
                startMs = timeMs; lastMovingMs = timeMs
                distKm = 0.0; verifiedKm = 0.0; netKwh = 0.0; regenKwh = 0.0; movingMs = 0; maxKmh = 0.0
                startLat = lat; startLon = lon; endLat = lat; endLon = lon
                startSoc = soc; endSoc = soc
                events.fill(0)
                gPeaks.reset(); gSeen = false
            } else return null
        }
        val d = distanceDeltaKm.takeIf { it.isFinite() && it > 0 } ?: 0.0
        distKm += d
        if (energyDeltaKwh != null && energyDeltaKwh.isFinite()) {
            verifiedKm += d
            netKwh += energyDeltaKwh
            if (energyDeltaKwh < 0) regenKwh += -energyDeltaKwh
        }
        if (speedKmh > maxKmh) maxKmh = speedKmh
        if (lat != null && lon != null) { endLat = lat; endLon = lon; if (startLat == null) { startLat = lat; startLon = lon } }
        if (soc != null) { endSoc = soc; if (startSoc == null) startSoc = soc }
        if (speedKmh >= stoppedKmh) { lastMovingMs = timeMs; movingMs += dt }

        val parked = gear == Gear.P
        val idle = timeMs - lastMovingMs >= idleEndMs
        return if (parked || idle) finish() else null
    }

    /** Yolculuğu şimdi bitirir (uygulama kapanırken). Kısa ise null. */
    fun finish(): TripRecord? {
        if (!active) return null
        active = false
        if (distKm < minKm) return null
        val energyOk = distKm > 0 && verifiedKm >= distKm * verifiedShare
        return TripRecord(
            startMs = startMs,
            endMs = maxOf(lastMovingMs, startMs),
            distanceKm = distKm,
            movingMs = movingMs,
            maxSpeedKmh = maxKmh,
            startLat = startLat, startLon = startLon, endLat = endLat, endLon = endLon,
            hardBrakes = events[DrivingEventType.HARD_BRAKE.ordinal],
            hardAccels = events[DrivingEventType.HARD_ACCEL.ordinal],
            hardCorners = events[DrivingEventType.HARD_CORNER.ordinal],
            energyKwh = if (energyOk) netKwh else null,
            regenKwh = if (energyOk) regenKwh else null,
            startSoc = startSoc, endSoc = endSoc,
            peakBrakeG = gPeaks.peaks.brakeG.takeIf { gSeen },
            peakAccelG = gPeaks.peaks.accelG.takeIf { gSeen },
            peakLateralG = gPeaks.peaks.maxLateralG.takeIf { gSeen },
        )
    }
}

/** Yolculuk günlüğü: en yeni başta, en çok [max] kayıt (küçük halka tampon), JSON olarak [store]'da. */
class TripLogStore(private val store: KeyValueStore, private val max: Int = 50) {
    fun load(): List<TripRecord> = decode(store.getString(KEY))

    fun add(t: TripRecord): List<TripRecord> {
        val list = (listOf(t) + load()).take(max)
        store.putString(KEY, encode(list))
        return list
    }

    fun delete(startMs: Long): List<TripRecord> {
        val list = load().filterNot { it.startMs == startMs }
        store.putString(KEY, encode(list))
        return list
    }

    fun clear() = store.putString(KEY, "[]")

    companion object {
        const val KEY = "trip_log_v1"

        fun encode(list: List<TripRecord>): String {
            val arr = JSONArray()
            list.forEach { t ->
                arr.put(JSONObject().apply {
                    put("s", t.startMs); put("e", t.endMs); put("d", t.distanceKm); put("m", t.movingMs); put("v", t.maxSpeedKmh)
                    putOpt("sla", t.startLat); putOpt("slo", t.startLon); putOpt("ela", t.endLat); putOpt("elo", t.endLon)
                    put("hb", t.hardBrakes); put("ha", t.hardAccels); put("hc", t.hardCorners)
                    putOpt("kwh", t.energyKwh); putOpt("rg", t.regenKwh)
                    putOpt("ss", t.startSoc?.toDouble()); putOpt("es", t.endSoc?.toDouble())
                    putOpt("gb", t.peakBrakeG); putOpt("ga", t.peakAccelG); putOpt("gl", t.peakLateralG)
                })
            }
            return arr.toString()
        }

        fun decode(s: String?): List<TripRecord> {
            if (s.isNullOrBlank()) return emptyList()
            val arr = runCatching { JSONArray(s) }.getOrNull() ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i ->
                runCatching {
                    val o = arr.getJSONObject(i)
                    fun d(k: String): Double? = if (o.has(k) && !o.isNull(k)) o.getDouble(k) else null
                    TripRecord(
                        startMs = o.getLong("s"), endMs = o.getLong("e"), distanceKm = o.getDouble("d"),
                        movingMs = o.optLong("m"), maxSpeedKmh = o.optDouble("v", 0.0),
                        startLat = d("sla"), startLon = d("slo"), endLat = d("ela"), endLon = d("elo"),
                        hardBrakes = o.optInt("hb"), hardAccels = o.optInt("ha"), hardCorners = o.optInt("hc"),
                        energyKwh = d("kwh"), regenKwh = d("rg"),
                        startSoc = d("ss")?.toFloat(), endSoc = d("es")?.toFloat(),
                        peakBrakeG = d("gb"), peakAccelG = d("ga"), peakLateralG = d("gl"),
                    )
                }.getOrNull()
            }
        }
    }
}
