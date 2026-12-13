package com.bivaydi.premium.core.vehicle.tripcomputer

import com.bivaydi.premium.core.vehicle.KeyValueStore
import java.util.Locale

/** Tamamlanmış şarj oturumu (yalnız doğrulanmış kaynaktan). */
data class ChargeSession(
    val startMs: Long,
    val endMs: Long,
    /** Bataryaya giren enerji (kWh, paket tarafı; şebekeden çekilen biraz daha fazladır). */
    val addedKwh: Double,
    val peakKw: Double,
    val startSoc: Float?,
    val endSoc: Float?,
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0)
    val avgKw: Double? get() = if (durationMs < 60_000) null else addedKwh / (durationMs / 3_600_000.0)
}

/**
 * Şarj oturumu algılayıcı (salt okunur). Paket gücü (OverDrive `power.packKw`) bataryaya girişte negatiftir.
 * Şarj = demo olmayan kaynak + araç duruyor + güç ≤ -[minChargeKw]. [gapMs]'den uzun kesinti oturumu bitirir.
 * [minKwh]'tan az enerji (ör. kısa ön ısıtma dalgalanması) kaydedilmez.
 */
class ChargeSessionDetector(
    private val minChargeKw: Double = 1.0,
    private val gapMs: Long = 120_000L,
    private val minKwh: Double = 0.5,
) {
    var charging: Boolean = false
        private set
    var currentKwh: Double = 0.0
        private set
    var currentKw: Double = 0.0
        private set

    private var startMs = 0L
    private var lastChargeMs = 0L
    private var lastMs = 0L
    private var peak = 0.0
    private var startSoc: Float? = null
    private var endSoc: Float? = null

    /** [isDemo] iken hiçbir şey sayılmaz. Biten oturumu döner. */
    fun feed(timeMs: Long, isDemo: Boolean, packKw: Double?, speedKmh: Double, soc: Float?): ChargeSession? {
        val dt = if (lastMs == 0L) 0L else (timeMs - lastMs).coerceIn(0L, 10_000L)
        lastMs = timeMs
        val chargingNow = !isDemo && packKw != null && packKw.isFinite() && packKw <= -minChargeKw && speedKmh < 1.0
        if (chargingNow) {
            val kw = -packKw!!
            if (!charging) {
                charging = true; startMs = timeMs; currentKwh = 0.0; peak = 0.0; startSoc = soc; endSoc = soc
            } else {
                currentKwh += kw * dt / 3_600_000.0
            }
            currentKw = kw
            if (kw > peak) peak = kw
            lastChargeMs = timeMs
            if (soc != null) { endSoc = soc; if (startSoc == null) startSoc = soc }
            return null
        }
        currentKw = 0.0
        // Sürüşe geçildiyse ya da uzun kesinti varsa bitir.
        if (charging && (speedKmh >= 1.0 || timeMs - lastChargeMs >= gapMs)) return end()
        return null
    }

    fun end(): ChargeSession? {
        if (!charging) return null
        charging = false
        currentKw = 0.0
        if (currentKwh < minKwh) return null
        return ChargeSession(startMs, lastChargeMs, currentKwh, peak, startSoc, endSoc)
    }
}

/** Şarj geçmişi (en çok [max], en yeni başta). */
class ChargeLogStore(private val store: KeyValueStore, private val max: Int = 30) {
    fun load(): List<ChargeSession> = decode(store.getString(KEY))

    fun add(c: ChargeSession): List<ChargeSession> {
        val list = (listOf(c) + load()).take(max)
        store.putString(KEY, list.joinToString(";") {
            listOf(it.startMs, it.endMs, f(it.addedKwh), f(it.peakKw), it.startSoc?.let { s -> f(s.toDouble()) } ?: "",
                it.endSoc?.let { s -> f(s.toDouble()) } ?: "").joinToString(",")
        })
        return list
    }

    private fun f(v: Double) = String.format(Locale.US, "%.3f", v)

    companion object {
        const val KEY = "charge_log_v1"

        fun decode(s: String?): List<ChargeSession> {
            if (s.isNullOrBlank()) return emptyList()
            return s.split(";").mapNotNull { part ->
                val p = part.split(",")
                if (p.size != 6) return@mapNotNull null
                ChargeSession(
                    startMs = p[0].toLongOrNull() ?: return@mapNotNull null,
                    endMs = p[1].toLongOrNull() ?: return@mapNotNull null,
                    addedKwh = p[2].toDoubleOrNull() ?: return@mapNotNull null,
                    peakKw = p[3].toDoubleOrNull() ?: 0.0,
                    startSoc = p[4].toFloatOrNull(),
                    endSoc = p[5].toFloatOrNull(),
                )
            }
        }
    }
}
