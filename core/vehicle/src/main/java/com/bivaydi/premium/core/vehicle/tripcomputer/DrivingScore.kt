package com.bivaydi.premium.core.vehicle.tripcomputer

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class DrivingEventType { HARD_BRAKE, HARD_ACCEL, HARD_CORNER }

data class DrivingEvent(val type: DrivingEventType, val timeMs: Long, val peakMps2: Double)

/** Eşikler (m/s²). 0,3 g ≈ 2,94 m/s². EV'nin güçlü kalkışı için hızlanma eşiği biraz daha yüksek. */
data class DrivingThresholds(
    val hardBrakeMps2: Double = 3.0,
    val hardAccelMps2: Double = 3.2,
    val hardCornerMps2: Double = 3.0,
    /** Bu hızın altında viraj ivmesi hesaplanmaz (GPS yönü düşük hızda güvenilmez). */
    val cornerMinSpeedKmh: Double = 20.0,
    /** Türev en az bu kadar zamana yayılır (1 Hz GPS gürültüsünü bastırır). */
    val derivativeWindowMs: Long = 1_000L,
    /** Olay bittikten sonra yeniden sayılmak için değerin eşiğin bu oranının altına inmesi gerekir. */
    val releaseFactor: Double = 0.6,
    /** İvmeölçer varsa olayın onayı için yatay ivme en az eşiğin bu oranı olmalı. */
    val accelConfirmFactor: Double = 0.5,
)

/**
 * Sert fren / sert hızlanma / sert viraj algılayıcı.
 * - Boyuna ivme: hız türevi (≥ [DrivingThresholds.derivativeWindowMs] pencere).
 * - Yanal ivme: v × yön değişim hızı (yalnız gerçek GPS yönüyle, düşük hızda değil).
 * - İvmeölçer (telefon/ünite yönü bilinmediğinden yalnız yatay büyüklük) varsa onay olarak kullanılır;
 *   GPS gürültüsünden doğan sahte olaylar elenir.
 * Her olay histerezisle bir kez sayılır.
 */
class DrivingEventDetector(private val th: DrivingThresholds = DrivingThresholds()) {
    private data class S(val t: Long, val vMps: Double, val bearing: Double?)

    private val window = ArrayDeque<S>()
    private val latched = BooleanArray(DrivingEventType.values().size)
    private var accelPeak = 0.0
    private var accelPeakAtMs = Long.MIN_VALUE

    /** Son hesaplanan boyuna / yanal ivme (m/s²); bilinmiyorsa null. Eğim/otomasyon gibi okuyucular için. */
    var lastLongitudinal: Double? = null
        private set
    var lastLateral: Double? = null
        private set

    /** İvmeölçerin yerçekimsiz yatay büyüklüğü (m/s²). */
    fun feedAccelerometer(timeMs: Long, horizontalMps2: Double) {
        if (!horizontalMps2.isFinite()) return
        if (timeMs - accelPeakAtMs > 1_500L || horizontalMps2 >= accelPeak) {
            accelPeak = horizontalMps2; accelPeakAtMs = timeMs
        }
    }

    fun reset() {
        window.clear(); latched.fill(false); lastLongitudinal = null; lastLateral = null
        accelPeak = 0.0; accelPeakAtMs = Long.MIN_VALUE
    }

    /** Hız örneği (km/s) ve varsa gerçek yön (derece). Algılanan olayları döner. */
    fun feed(timeMs: Long, speedKmh: Double, bearingDeg: Double?): List<DrivingEvent> {
        if (!speedKmh.isFinite() || speedKmh < 0) return emptyList()
        if (window.isNotEmpty() && timeMs <= window.last().t) return emptyList()
        // Uzun boşluk (tünel) → türev anlamsız, baştan.
        if (window.isNotEmpty() && timeMs - window.last().t > 5_000L) window.clear()
        window.addLast(S(timeMs, speedKmh / 3.6, bearingDeg))
        while (window.size > 2 && timeMs - window[1].t >= th.derivativeWindowMs) window.removeFirst()
        val first = window.first()
        val dtS = (timeMs - first.t) / 1000.0
        if (dtS * 1000 < th.derivativeWindowMs * 0.8) return emptyList()

        val cur = window.last()
        val longA = (cur.vMps - first.vMps) / dtS
        val lat = if (cur.bearing != null && first.bearing != null && speedKmh >= th.cornerMinSpeedKmh) {
            val dRad = Math.toRadians(wrapDeg(cur.bearing - first.bearing))
            (cur.vMps + first.vMps) / 2.0 * dRad / dtS
        } else null
        lastLongitudinal = longA
        lastLateral = lat

        val accelOk = accelPeakAtMs == Long.MIN_VALUE || timeMs - accelPeakAtMs > 3_000L
        fun confirmed(thr: Double) = accelOk || accelPeak >= thr * th.accelConfirmFactor

        val out = ArrayList<DrivingEvent>(1)
        check(DrivingEventType.HARD_BRAKE, -longA, th.hardBrakeMps2, timeMs, ::confirmed)?.let(out::add)
        check(DrivingEventType.HARD_ACCEL, longA, th.hardAccelMps2, timeMs, ::confirmed)?.let(out::add)
        val latAbs = lat?.let { abs(it) } ?: 0.0
        check(DrivingEventType.HARD_CORNER, latAbs, th.hardCornerMps2, timeMs, ::confirmed)?.let(out::add)
        return out
    }

    private fun check(type: DrivingEventType, value: Double, thr: Double, t: Long, confirmed: (Double) -> Boolean): DrivingEvent? {
        val i = type.ordinal
        if (latched[i]) {
            if (value < thr * th.releaseFactor) latched[i] = false
            return null
        }
        if (value >= thr && confirmed(thr)) {
            latched[i] = true
            return DrivingEvent(type, t, value)
        }
        return null
    }

    companion object {
        /** -180..180'e sarar. */
        fun wrapDeg(d: Double): Double {
            var x = d % 360.0
            if (x > 180.0) x -= 360.0
            if (x < -180.0) x += 360.0
            return x
        }

        /**
         * Ham ivme ile yerçekimi vektöründen yatay (yola paralel) ivme büyüklüğü (m/s²):
         * lineer ivmeden yerçekimi yönündeki bileşen çıkarılır. Cihazın araçtaki yönü bilinmese de doğrudur.
         */
        fun horizontalMagnitude(lx: Double, ly: Double, lz: Double, gx: Double, gy: Double, gz: Double): Double {
            val gn = sqrt(gx * gx + gy * gy + gz * gz)
            if (gn < 1e-6) return sqrt(lx * lx + ly * ly + lz * lz)
            val dot = (lx * gx + ly * gy + lz * gz) / gn
            val hx = lx - dot * gx / gn
            val hy = ly - dot * gy / gn
            val hz = lz - dot * gz / gn
            return sqrt(hx * hx + hy * hy + hz * hz)
        }
    }
}

/** Yolculuk puanı ve öneri. */
object DrivingScore {
    /** Puanın anlamlı olması için en az mesafe. */
    const val MIN_KM = 1.0

    /**
     * 0–100 puan. Olaylar 10 km başına normalleştirilir (kısa yolculuk tek olayla çökmesin, uzun yolculuk
     * olayları seyreltmesin). Ceza: fren 8, hızlanma 5, viraj 6 puan / 10 km. Mesafe yetersizse null.
     */
    fun score(distanceKm: Double, brakes: Int, accels: Int, corners: Int): Int? {
        if (!distanceKm.isFinite() || distanceKm < MIN_KM) return null
        val per10 = 10.0 / maxOf(distanceKm, 10.0)
        val penalty = (brakes * 8.0 + accels * 5.0 + corners * 6.0) * per10
        return (100.0 - penalty).roundToInt().coerceIn(0, 100)
    }

    /** Kısa öneri (bir cümle); en baskın olay türüne göre. */
    fun tip(score: Int?, brakes: Int, accels: Int, corners: Int): String {
        if (score == null) return "Puan için en az 1 km sürüş gerekir."
        if (brakes + accels + corners == 0) return "Akıcı sürüş — sert olay yok."
        val worst = listOf(
            DrivingEventType.HARD_BRAKE to brakes * 8,
            DrivingEventType.HARD_ACCEL to accels * 5,
            DrivingEventType.HARD_CORNER to corners * 6,
        ).maxByOrNull { it.second }!!.first
        return when (worst) {
            DrivingEventType.HARD_BRAKE -> "Takip mesafesini açın; erken ayak çekmek rejenerasyonla enerji de kazandırır."
            DrivingEventType.HARD_ACCEL -> "Kalkışlarda pedalı kademeli verin; tüketim belirgin düşer."
            DrivingEventType.HARD_CORNER -> "Virajdan önce yavaşlayın, viraj içinde sabit hızla dönün."
        }
    }
}
