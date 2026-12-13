package com.bivaydi.premium.core.vehicle.tripcomputer

import com.bivaydi.premium.core.vehicle.KeyValueStore
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

const val STANDARD_G = 9.80665

/** Basit 3B vektör yardımcıları (saf, testli). */
data class Vec3(val x: Double, val y: Double, val z: Double) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(k: Double) = Vec3(x * k, y * k, z * k)
    infix fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
    infix fun cross(o: Vec3) = Vec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    val norm: Double get() = sqrt(this dot this)
    fun unit(): Vec3? = norm.takeIf { it > 1e-9 }?.let { this * (1.0 / it) }
    /** Bu vektörün [n] birim normaline dik düzleme izdüşümü. */
    fun projectOnPlane(n: Vec3): Vec3 = this - n * (this dot n)
    fun angleDeg(o: Vec3): Double {
        val d = norm * o.norm
        if (d < 1e-12) return 0.0
        return Math.toDegrees(acos(((this dot o) / d).coerceIn(-1.0, 1.0)))
    }

    companion object { val ZERO = Vec3(0.0, 0.0, 0.0) }
}

enum class GSource(val label: String) {
    /** Kalibre edilmiş ivmeölçer: boyuna + yanal. */
    ACCELEROMETER("İvmeölçer"),
    /** İvmeölçer var ama ileri ekseni henüz bilinmiyor: yalnız toplam yatay g. */
    ACCELEROMETER_UNCALIBRATED("İvmeölçer · kalibre ediliyor"),
    /** İvmeölçer yok: GPS hız türevi + yön değişimi. */
    GPS("GPS"),
}

/**
 * Anlık g. [longG] + hızlanma / − fren, [latG] + sağa / − sola (araç sağa dönerken merkezcil ivme sağa).
 * Kalibrasyon yokken [longG]/[latG] null, yalnız [totalG] (yatay büyüklük) anlamlıdır.
 */
data class GSample(val timeMs: Long, val longG: Double?, val latG: Double?, val totalG: Double, val source: GSource)

data class GPeaks(val brakeG: Double = 0.0, val accelG: Double = 0.0, val leftG: Double = 0.0, val rightG: Double = 0.0) {
    val maxLateralG: Double get() = max(leftG, rightG)
}

/** Tepe değer takibi (pozitif büyüklükler). */
class GPeakTracker {
    var peaks = GPeaks()
        private set

    fun feed(longG: Double?, latG: Double?) {
        var p = peaks
        if (longG != null && longG.isFinite()) {
            if (longG > p.accelG) p = p.copy(accelG = longG)
            if (-longG > p.brakeG) p = p.copy(brakeG = -longG)
        }
        if (latG != null && latG.isFinite()) {
            if (latG > p.rightG) p = p.copy(rightG = latG)
            if (-latG > p.leftG) p = p.copy(leftG = -latG)
        }
        peaks = p
    }

    fun reset() { peaks = GPeaks() }
}

/** Birinci derece alçak geçiren süzgeç; kesim frekansı [cutoffHz], örnek aralığı değişken. */
class LowPass(private val cutoffHz: Double) {
    private var y: Vec3? = null
    private var lastMs = 0L
    fun reset() { y = null; lastMs = 0L }
    fun feed(tMs: Long, x: Vec3): Vec3 {
        val prev = y
        if (prev == null) { y = x; lastMs = tMs; return x }
        if (tMs <= lastMs) return prev
        // Kapılı güncellemelerde (uzun boşluk) tek örnek süzgeci sıçratmasın: adım en çok 100 ms sayılır.
        val dt = min(tMs - lastMs, 100L) / 1000.0
        lastMs = tMs
        val rc = 1.0 / (2.0 * PI * cutoffHz)
        val a = dt / (rc + dt)
        val out = prev + (x - prev) * a
        y = out
        return out
    }
}

/** Son [windowMs] içindeki örnekler (G-G diyagramındaki iz). */
class GTrail(private val windowMs: Long = 3_000L, private val maxPoints: Int = 120) {
    private val q = ArrayDeque<GSample>()
    fun add(s: GSample): List<GSample> {
        q.addLast(s)
        while (q.isNotEmpty() && s.timeMs - q.first().timeMs > windowMs) q.removeFirst()
        while (q.size > maxPoints) q.removeFirst()
        return q.toList()
    }
    fun clear() = q.clear()
}

/**
 * Araca sabit, yönü bilinmeyen cihazın ivmeölçerinden araç eksenlerinde g.
 *
 * 1. Yerçekimi ("yukarı" okuması) yavaş alçak geçiren süzgeçle bulunur; yalnız ‖ham‖ ≈ 1 g iken güncellenir
 *    (süren hızlanma/fren yerçekimi kestirimini eğmesin).
 * 2. Ham − yerçekimi → yerçekimine dik düzleme izdüşüm = yatay ivme; ~5 Hz alçak geçiren süzgeçten geçer.
 * 3. İleri eksen: araç düz giderken (GPS yanal ivmesi küçük) GPS hız türeviyle belirgin hızlanma/fren olduğunda
 *    o anki ortalama yatay vektör × işaret(GPS ivmesi) toplanır. Yeterli ve tutarlı örnek birikince birim vektör
 *    ileri eksen olur. Sağ eksen = ileri × yukarı. Kalıcı saklanır; cihazın duruşu (>15°) değişirse geçersizdir.
 */
class GForceCalibrator(
    private val store: KeyValueStore? = null,
    private val gravityCutoffHz: Double = 0.03,
    /** Ham büyüklük 1 g'ye bu oranda yakınsa yerçekimi güncellenir (0,2 g hızlanma ≈ %2). */
    private val gravityGate: Double = 0.02,
    private val noiseCutoffHz: Double = 5.0,
    private val minPairs: Int = 12,
    private val minGpsAccelMps2: Double = 0.8,
    private val maxGpsLateralMps2: Double = 0.6,
    private val minCoherence: Double = 0.75,
    private val maxTiltDeg: Double = 15.0,
) {
    private val gravityLp = LowPass(gravityCutoffHz)
    private val noiseLp = LowPass(noiseCutoffHz)
    private var up: Vec3? = null
    private var horizontal = Vec3.ZERO
    private var lastAccelMs = Long.MIN_VALUE

    // GPS çiftleme için iki GPS örneği arasındaki yatay ortalama
    private var hSum = Vec3.ZERO
    private var hCount = 0

    // Kalibrasyon birikimi
    private var calSum = Vec3.ZERO
    private var calAbsSum = 0.0
    private var calPairs = 0

    var forward: Vec3? = null
        private set
    /** Kalibrasyon anındaki "yukarı" (cihaz duruşu değişti mi diye). */
    private var calUp: Vec3? = null

    val calibrated: Boolean get() = forward != null
    /** 0..1 ilerleme (arayüz için). */
    val progress: Double get() = if (calibrated) 1.0 else min(1.0, calPairs.toDouble() / minPairs)

    init { load() }

    /** Son ivmeölçer örneğinin zamanı (tazelik için); hiç yoksa null. */
    val lastAccelTimeMs: Long? get() = lastAccelMs.takeIf { it != Long.MIN_VALUE }

    /** Ham ivmeölçer (m/s², cihaz ekseni). Araç ekseninde örnek döner (yerçekimi henüz bilinmiyorsa null). */
    fun feedAccel(tMs: Long, raw: Vec3): GSample? {
        if (!raw.x.isFinite() || !raw.y.isFinite() || !raw.z.isFinite()) return null
        lastAccelMs = tMs
        val n = raw.norm
        val curUp = up
        if (curUp == null || abs(n - STANDARD_G) < gravityGate * STANDARD_G) up = gravityLp.feed(tMs, raw)
        val u = up?.unit() ?: return null
        // Cihaz yerinden oynadıysa kalibrasyon geçersiz.
        calUp?.let { if (it.angleDeg(u) > maxTiltDeg) invalidate() }
        val h = noiseLp.feed(tMs, (raw - (up ?: raw)).projectOnPlane(u))
        horizontal = h
        hSum += h; hCount++
        return sampleFrom(tMs, h, u)
    }

    private fun sampleFrom(tMs: Long, h: Vec3, u: Vec3): GSample {
        val total = h.norm / STANDARD_G
        val f = forward?.projectOnPlane(u)?.unit()
        if (f == null) return GSample(tMs, null, null, total, GSource.ACCELEROMETER_UNCALIBRATED)
        val right = f cross u
        return GSample(tMs, (h dot f) / STANDARD_G, (h dot right) / STANDARD_G, total, GSource.ACCELEROMETER)
    }

    /**
     * GPS'ten boyuna/yanal ivme geldi (m/s²; ~1 sn pencere). Son GPS örneğinden bu yana biriken yatay ortalamayla
     * eşlenir. Kalibrasyon tamamlanırsa true döner.
     */
    fun onGpsAccel(longMps2: Double?, latMps2: Double?, speedKmh: Double): Boolean {
        val mean = if (hCount > 0) hSum * (1.0 / hCount) else null
        hSum = Vec3.ZERO; hCount = 0
        if (calibrated || mean == null || longMps2 == null) return false
        val u = up?.unit() ?: return false
        if (speedKmh < 10.0 || abs(longMps2) < minGpsAccelMps2) return false
        if (latMps2 == null || abs(latMps2) > maxGpsLateralMps2) return false
        val hm = mean.projectOnPlane(u)
        if (hm.norm < 0.3 * minGpsAccelMps2) return false
        val signed = if (longMps2 > 0) hm else hm * -1.0
        calSum += signed; calAbsSum += hm.norm; calPairs++
        if (calPairs >= minPairs) {
            val coherence = calSum.norm / calAbsSum
            if (coherence >= minCoherence) {
                forward = calSum.projectOnPlane(u).unit()
                calUp = u
                save()
                return forward != null
            }
            // Tutarsız (cihaz oynadı ya da yol karışık): en eskiyi seyreltip devam et.
            calSum *= 0.5; calAbsSum *= 0.5; calPairs = minPairs / 2
        }
        return false
    }

    fun recalibrate() {
        invalidate()
        store?.putString(KEY, "")
    }

    private fun invalidate() {
        forward = null; calUp = null
        calSum = Vec3.ZERO; calAbsSum = 0.0; calPairs = 0
    }

    private fun save() {
        val f = forward ?: return
        val u = calUp ?: return
        store?.putString(KEY, listOf(f.x, f.y, f.z, u.x, u.y, u.z).joinToString(",") { String.format(Locale.US, "%.6f", it) })
    }

    private fun load() {
        val p = store?.getString(KEY)?.split(",")?.mapNotNull { it.toDoubleOrNull() } ?: return
        if (p.size != 6) return
        val f = Vec3(p[0], p[1], p[2]).unit() ?: return
        val u = Vec3(p[3], p[4], p[5]).unit() ?: return
        forward = f; calUp = u
    }

    companion object {
        const val KEY = "gforce_axis_v1"

        /** GPS yedeği: boyuna = hız türevi, yanal = v × yön değişimi (m/s² → g). */
        fun fromGps(tMs: Long, longMps2: Double?, latMps2: Double?): GSample? {
            if (longMps2 == null) return null
            val lg = longMps2 / STANDARD_G
            val la = latMps2?.let { it / STANDARD_G }
            return GSample(tMs, lg, la, sqrt(lg * lg + (la ?: 0.0) * (la ?: 0.0)), GSource.GPS)
        }
    }
}
