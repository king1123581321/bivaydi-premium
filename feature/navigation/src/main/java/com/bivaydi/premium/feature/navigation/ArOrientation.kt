package com.bivaydi.premium.feature.navigation

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * AR katmanı için yönelim yumuşatma (saf, Android'siz, birim testli).
 *
 * Kafa ünitesi araca sabit olduğundan, cihazın dönme-vektörü sensöründen gelen "dünya yukarı" vektörünün
 * uzun vadeli tabana göre DEĞİŞİMİ aracın anlık yunuslama (fren/ivme, tümsek) ve yalpasını verir. Sabit
 * montaj açısı ve yokuş eğimi taban tarafından yutulur (yokuşta kamera da yolla aynı eğimde olduğu için
 * ufuk kaymaz). Ekran dikey ya da yatay dursa da hesap aynıdır: ileri yön ekran normalinin tersidir.
 */

/** Yunuslama (+ burun yukarı) ve yalpa (+ sağ taraf aşağı), derece. */
data class Tilt(val pitchDeg: Double, val rollDeg: Double) {
    companion object {
        val ZERO = Tilt(0.0, 0.0)
    }
}

/**
 * Kritik sönümlü ikinci derece takipçi (yay-damper, ζ = 1; "SmoothCD"). Aşma yapmaz, her dt için kararlı.
 * [smoothTimeS] ≈ hedefe varış süresi.
 */
class CriticallyDampedFilter(private val smoothTimeS: Double) {
    var value: Double = 0.0
        private set
    private var velocity = 0.0
    var initialized = false
        private set

    fun reset(to: Double? = null) {
        if (to == null) { initialized = false; value = 0.0 } else { initialized = true; value = to }
        velocity = 0.0
    }

    fun update(target: Double, dtS: Double): Double {
        if (!initialized || !target.isFinite()) {
            if (target.isFinite()) { value = target; initialized = true }
            velocity = 0.0
            return value
        }
        val dt = dtS.coerceIn(0.0, 1.0)
        if (dt <= 0.0) return value
        val omega = 2.0 / smoothTimeS.coerceAtLeast(1e-3)
        val x = omega * dt
        val e = 1.0 / (1.0 + x + 0.48 * x * x + 0.235 * x * x * x)
        val change = value - target
        val temp = (velocity + omega * change) * dt
        velocity = (velocity - omega * temp) * e
        value = target + (change + temp) * e
        return value
    }
}

/**
 * Cihazın "dünya yukarı" vektöründen (cihaz koordinatlarında, dönme matrisinin 3. satırı) aracın anlık
 * yunuslama/yalpasını üretir: taban (yavaş EMA, [baselineTauS]) çıkarılır, kritik sönümlü filtreyle
 * yumuşatılır, ±[maxDeg] ile sınırlanır. Araç duruyorken (hız < [stillSpeedMps]) çıktı sıfıra iner ve
 * taban hızla yerleşir (ölü bant); küçük titremeler [deadbandDeg] altında yok sayılır.
 */
class TiltSmoother(
    private val smoothTimeS: Double = 0.35,
    private val baselineTauS: Double = 15.0,
    private val stillBaselineTauS: Double = 1.5,
    private val stillSpeedMps: Double = 1.0,
    private val deadbandDeg: Double = 0.25,
    private val maxDeg: Double = 4.0,
) {
    private var base: DoubleArray? = null
    private var lastMs: Long? = null
    private val pitch = CriticallyDampedFilter(smoothTimeS)
    private val roll = CriticallyDampedFilter(smoothTimeS)

    var current: Tilt = Tilt.ZERO
        private set

    fun reset() {
        base = null; lastMs = null; pitch.reset(); roll.reset(); current = Tilt.ZERO
    }

    fun update(upX: Double, upY: Double, upZ: Double, nowMs: Long, speedMps: Double): Tilt {
        val n = sqrt(upX * upX + upY * upY + upZ * upZ)
        if (!n.isFinite() || n < 1e-6) return current
        val u = doubleArrayOf(upX / n, upY / n, upZ / n)
        val dtS = lastMs?.let { ((nowMs - it).coerceIn(0L, 1_000L)) / 1000.0 } ?: 0.0
        lastMs = nowMs
        val still = speedMps < stillSpeedMps
        val b = base ?: u.copyOf().also { base = it }
        // Taban: yavaş üstel ortalama (durunca hızlı yerleşir)
        val tau = if (still) stillBaselineTauS else baselineTauS
        val a = if (dtS <= 0.0) 0.0 else 1.0 - exp(-dtS / tau)
        for (i in 0..2) b[i] += (u[i] - b[i]) * a
        normalize(b)

        val raw = if (still) Tilt.ZERO else relativeTilt(b, u)
        val tp = applyDeadband(raw.pitchDeg).coerceIn(-maxDeg, maxDeg)
        val tr = applyDeadband(raw.rollDeg).coerceIn(-maxDeg, maxDeg)
        if (!pitch.initialized) { pitch.reset(0.0); roll.reset(0.0) }
        current = Tilt(pitch.update(tp, dtS), roll.update(tr, dtS))
        return current
    }

    private fun applyDeadband(v: Double): Double = if (abs(v) < deadbandDeg) 0.0 else v

    companion object {
        /**
         * [base] yukarı vektörüne göre [u]'nun yunuslama/yalpası (derece). İleri yön = ekran normalinin tersi
         * (−Z) tabana dik izdüşümü; sağ = ileri × yukarı.
         */
        fun relativeTilt(base: DoubleArray, u: DoubleArray): Tilt {
            // ileri ≈ −Z, tabana dik bileşen (ekran neredeyse yatay yatıyorsa +Y'ye düş)
            var f = doubleArrayOf(0.0, 0.0, -1.0)
            var dot = f[0] * base[0] + f[1] * base[1] + f[2] * base[2]
            if (abs(dot) > 0.95) {
                f = doubleArrayOf(0.0, 1.0, 0.0)
                dot = base[1]
            }
            for (i in 0..2) f[i] -= dot * base[i]
            if (!normalize(f)) return Tilt.ZERO
            val r = cross(f, base)
            val uUp = u[0] * base[0] + u[1] * base[1] + u[2] * base[2]
            val uF = u[0] * f[0] + u[1] * f[1] + u[2] * f[2]
            val uR = u[0] * r[0] + u[1] * r[1] + u[2] * r[2]
            // Burun kalkınca dünya-yukarı araç çerçevesinde ileri doğru eğilir; sağ taraf inince sola.
            val pitchDeg = Math.toDegrees(atan2(uF, uUp))
            val rollDeg = Math.toDegrees(atan2(-uR, uUp))
            return Tilt(pitchDeg, rollDeg)
        }

        private fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(
            a[1] * b[2] - a[2] * b[1],
            a[2] * b[0] - a[0] * b[2],
            a[0] * b[1] - a[1] * b[0],
        )

        private fun normalize(v: DoubleArray): Boolean {
            val n = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
            if (!n.isFinite() || n < 1e-9) return false
            for (i in 0..2) v[i] /= n
            return true
        }

        /** Burun [pitchDeg] kalkınca ufkun ekranda aşağı kayması (ekran yüksekliğinin oranı). */
        fun horizonShiftFraction(pitchDeg: Double, widthPx: Float, heightPx: Float, horizontalFovDeg: Double): Double {
            if (widthPx <= 0f || heightPx <= 0f) return 0.0
            val focal = (widthPx / 2.0) / kotlin.math.tan(Math.toRadians(horizontalFovDeg / 2.0))
            return focal * kotlin.math.tan(Math.toRadians(pitchDeg)) / heightPx
        }
    }
}

/**
 * GPS yönü yumuşatma: dairesel (359° ↔ 1°) üstel ortalama, açısal hız sınırı, durunca/yön yokken dondurma.
 */
class BearingSmoother(
    private val tauS: Double = 0.6,
    private val minSpeedMps: Double = 1.5,
    private val maxRateDegPerS: Double = 120.0,
) {
    var bearingDeg: Double? = null
        private set
    private var lastMs: Long? = null

    fun reset() { bearingDeg = null; lastMs = null }

    fun update(rawDeg: Double, hasBearing: Boolean, speedMps: Double, nowMs: Long): Double? {
        val dtS = lastMs?.let { ((nowMs - it).coerceIn(0L, 5_000L)) / 1000.0 } ?: 0.0
        lastMs = nowMs
        if (!hasBearing || !rawDeg.isFinite() || speedMps < minSpeedMps) return bearingDeg
        val cur = bearingDeg ?: return wrap360(rawDeg).also { bearingDeg = it }
        val delta = wrap180(rawDeg - cur)
        val a = if (dtS <= 0.0) 1.0 else 1.0 - exp(-dtS / tauS)
        val maxStep = if (dtS <= 0.0) 180.0 else maxRateDegPerS * dtS
        val step = (delta * a).coerceIn(-maxStep, maxStep)
        return wrap360(cur + step).also { bearingDeg = it }
    }

    companion object {
        fun wrap180(deg: Double): Double {
            var d = deg % 360.0
            if (d > 180.0) d -= 360.0
            if (d <= -180.0) d += 360.0
            return d
        }

        fun wrap360(deg: Double): Double {
            val d = deg % 360.0
            return if (d < 0) d + 360.0 else d
        }
    }
}
