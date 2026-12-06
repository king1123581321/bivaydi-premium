package com.bivaydi.premium.feature.navigation.assist

import com.bivaydi.premium.feature.navigation.vision.LaneFit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/*
 * Zamansal yumuşatma (saf Kotlin, Android'siz, birim test edilir).
 * Girdiler tek kameradan TAHMİNDİR; buradaki her şey yalnız UYARI kararını sakinleştirmek içindir.
 * Araca hiçbir komut gönderilmez.
 */

/**
 * Tek değişkenli Kalman süzgeci (rastgele yürüyüş modeli), kare aralığına (dt) duyarlı.
 * Ölçüm gürültüsü algılama güveniyle ters ölçeklenir: düşük güvenli ölçüm tahmini az oynatır.
 *
 * @param processNoisePerS Saniyede eklenen süreç varyansı (değerin ne kadar hızlı değişebileceği).
 * @param measurementNoise Güven = 1 iken ölçüm varyansı.
 */
class ScalarKalman(
    val processNoisePerS: Double,
    val measurementNoise: Double,
    val minConfidence: Float = 0.1f,
) {
    var estimate: Double = 0.0
        private set
    var variance: Double = 0.0
        private set
    var initialized: Boolean = false
        private set

    /** Ölçümü işler, yeni tahmini döndürür. Sonlu olmayan ölçüm yok sayılır. */
    fun update(measurement: Double, dtS: Double, confidence: Float = 1f): Double {
        if (!measurement.isFinite()) return estimate
        val r = measurementNoise / confidence.coerceIn(minConfidence, 1f)
        if (!initialized) {
            estimate = measurement
            variance = r
            initialized = true
            return estimate
        }
        predict(dtS)
        val k = variance / (variance + r)
        estimate += k * (measurement - estimate)
        variance *= (1.0 - k)
        return estimate
    }

    /** Ölçümsüz zaman ilerletme: belirsizlik büyür, tahmin aynı kalır. */
    fun predict(dtS: Double) {
        val dt = if (dtS.isFinite()) dtS.coerceIn(0.0, MAX_DT_S) else 0.0
        variance += processNoisePerS * dt
    }

    fun reset() {
        estimate = 0.0
        variance = 0.0
        initialized = false
    }

    companion object {
        const val MAX_DT_S = 1.0
    }
}

/**
 * Şerit çizgisi polinomu (x = a·y² + b·y + c) izleyicisi: her katsayı ayrı [ScalarKalman] ile,
 * güvene göre ağırlıklı ve dt'ye duyarlı yumuşatılır. Görüntü motoru zaten hafif bir EMA uyguluyor;
 * bu yüzden kazanç yüksek tutulur (gecikme ≈ 1 kare), amaç tek kare titremeleri bastırmaktır.
 *
 * Ani sıçrama (≈ yanlış eşleşme / şerit değişimi) ya da çizginin kaybolması izleyiciyi sıfırlar:
 * eski çizgi "uydurulup" sürdürülmez.
 */
class LaneFitTracker(
    /** Değerlendirme satırında bu kadar (normalize) sıçrama → yeniden başla. */
    val jumpReset: Double = 0.12,
    /** Ardışık iki kare arası bundan uzunsa (ms) eski tahmine güvenme. */
    val maxGapMs: Long = 600L,
) {
    // Eğrilik (a) en gürültülü katsayı: en çok o yumuşatılır. c (konum) en az.
    private val ka = ScalarKalman(processNoisePerS = 2.5e-3, measurementNoise = 1.0e-2)
    private val kb = ScalarKalman(processNoisePerS = 1.0e-3, measurementNoise = 2.0e-3)
    private val kc = ScalarKalman(processNoisePerS = 5.0e-4, measurementNoise = 1.0e-4)
    private var lastMs: Long? = null
    private var last: LaneFit? = null

    fun update(fit: LaneFit?, timestampMs: Long): LaneFit? {
        if (fit == null || !fit.a.isFinite() || !fit.b.isFinite() || !fit.c.isFinite()) {
            reset()
            return null
        }
        val prevMs = lastMs
        val prev = last
        val dtMs = if (prevMs == null) -1L else timestampMs - prevMs
        if (prev == null || dtMs !in 0..maxGapMs || abs(prev.xAt(JUMP_Y) - fit.xAt(JUMP_Y)) > jumpReset) {
            reset()
        }
        val dtS = (if (dtMs > 0) dtMs else 0L) / 1000.0
        val conf = fit.confidence
        val out = fit.copy(
            a = ka.update(fit.a, dtS, conf),
            b = kb.update(fit.b, dtS, conf),
            c = kc.update(fit.c, dtS, conf),
        )
        lastMs = timestampMs
        last = out
        return out
    }

    fun reset() {
        ka.reset(); kb.reset(); kc.reset()
        lastMs = null
        last = null
    }

    companion object {
        private const val JUMP_Y = 0.9
    }
}

/**
 * Öndeki aracın izlenen durumu.
 * @property distanceM Yumuşatılmış ≈ mesafe (m).
 * @property rangeRateMps Mesafenin değişim hızı (m/sn); − yaklaşıyor, + uzaklaşıyor.
 * @property updates Bu izde işlenen ölçüm sayısı (hız tahmini için olgunluk ölçüsü).
 * @property coasting Bu karede ölçüm yoktu; değer tahminden ilerletildi.
 * @property generation İz her sıfırlandığında artar (yeni hedef ≠ eski hedef).
 */
data class LeadTrack(
    val distanceM: Float,
    val rangeRateMps: Float,
    val updates: Int,
    val coasting: Boolean,
    val generation: Int,
)

/**
 * Öndeki araç mesafesi için iki durumlu (mesafe + mesafe değişim hızı) sabit hızlı Kalman süzgeci.
 * Tek değişkenli yumuşatmanın genişletilmişi: mesafenin türevini (yaklaşma hızını) ayrıca ve gürültüsüz
 * biçimde verir; çarpışma zamanı (TTC) bundan hesaplanır.
 *
 * Ölçüm gürültüsü mesafeyle büyür (tek kamerada uzak = belirsiz) ve algılama güveniyle ters ölçeklenir.
 * Ani sıçrama (başka araç öne geçti / yanlış algılama) izi sıfırlar; kısa ölçüm kayıplarında
 * [maxCoastMs] boyunca tahminle ilerler, sonra iz düşer.
 */
class LeadRangeTracker(
    /** Göreli ivme gürültüsü (m/sn²). */
    val accelNoise: Double = 4.0,
    val minSigmaM: Double = 0.5,
    /** Mesafeye oranla ölçüm hatası (σ ≈ oran · mesafe). */
    val relSigma: Double = 0.06,
    val initRangeRateSigma: Double = 8.0,
    val gateMinM: Double = 6.0,
    val gateRel: Double = 0.35,
    val maxCoastMs: Long = 600L,
) {
    private var d = 0.0
    private var v = 0.0
    private var p00 = 0.0
    private var p01 = 0.0
    private var p11 = 0.0
    private var updates = 0
    private var lastUpdateMs = 0L
    private var lastStepMs = 0L
    private var generation = 0
    private var active = false

    /** İz var mı (en az bir ölçümle başlamış ve düşmemiş). */
    val isActive: Boolean get() = active

    /**
     * Bir kare işler. [measurementM] null → bu karede öndeki araç yok (kısa süre tahminle sürdürülür).
     * @return Güncel iz ya da iz yoksa null.
     */
    fun update(timestampMs: Long, measurementM: Float?, confidence: Float = 1f): LeadTrack? {
        val z = measurementM?.toDouble()?.takeIf { it.isFinite() && it > 0.0 }
        if (!active) {
            if (z == null) return null
            start(z, timestampMs, confidence)
            return snapshot(coasting = false)
        }
        val dtMs = timestampMs - lastStepMs
        val stale = dtMs < 0 || timestampMs - lastUpdateMs > maxCoastMs
        if (stale) {
            // Saat geri gitti ya da uzun kesinti: eski hız tahmini geçersiz → iz düşer / yeni iz.
            if (z == null) {
                drop()
                return null
            }
            start(z, timestampMs, confidence)
            return snapshot(coasting = false)
        }
        predict(dtMs / 1000.0)
        lastStepMs = timestampMs
        if (z == null) return snapshot(coasting = true)

        val innovation = z - d
        if (abs(innovation) > max(gateMinM, gateRel * d)) {
            start(z, timestampMs, confidence)
            return snapshot(coasting = false)
        }
        val r = measurementVariance(z, confidence)
        val s = p00 + r
        val k0 = p00 / s
        val k1 = p01 / s
        d += k0 * innovation
        v += k1 * innovation
        val np00 = (1 - k0) * p00
        val np01 = (1 - k0) * p01
        val np11 = p11 - k1 * p01
        p00 = np00; p01 = np01; p11 = np11
        if (d < 0.1) d = 0.1
        updates++
        lastUpdateMs = timestampMs
        return snapshot(coasting = false)
    }

    fun reset() {
        drop()
        generation = 0
    }

    private fun drop() {
        active = false
        updates = 0
        d = 0.0; v = 0.0; p00 = 0.0; p01 = 0.0; p11 = 0.0
    }

    private fun start(z: Double, timestampMs: Long, confidence: Float) {
        d = z
        v = 0.0
        p00 = measurementVariance(z, confidence)
        p01 = 0.0
        p11 = initRangeRateSigma * initRangeRateSigma
        updates = 1
        lastUpdateMs = timestampMs
        lastStepMs = timestampMs
        generation++
        active = true
    }

    private fun predict(dtS0: Double) {
        val dt = dtS0.coerceIn(0.0, 1.0)
        if (dt == 0.0) return
        d += v * dt
        if (d < 0.1) d = 0.1
        val q = accelNoise * accelNoise
        val dt2 = dt * dt
        val n00 = p00 + 2 * dt * p01 + dt2 * p11 + q * dt2 * dt2 / 4
        val n01 = p01 + dt * p11 + q * dt2 * dt / 2
        val n11 = p11 + q * dt2
        p00 = n00; p01 = n01; p11 = n11
    }

    private fun measurementVariance(z: Double, confidence: Float): Double {
        val sigma = max(minSigmaM, relSigma * z)
        return sigma * sigma / confidence.coerceIn(0.1f, 1f)
    }

    private fun snapshot(coasting: Boolean) =
        LeadTrack(d.toFloat(), v.toFloat(), updates, coasting, generation)
}

/** Çarpışma zamanı (TTC) hesabı — saf, tahmine dayalı. */
object CollisionMath {
    /** Öndeki araç, oncoming değilse, bizden en fazla bu kadar (m/sn) hızlı "yaklaşabilir" (gürültü payı). */
    const val CLOSING_MARGIN_MPS = 1.5f

    /**
     * ≈ çarpışma zamanı (sn) = mesafe / yaklaşma hızı.
     * Yaklaşma hızı mesafe türevinden gelir ve GPS hızımız + küçük bir payla sınırlanır: duran ya da
     * yavaş giden bir araçla tek kamera gürültüsü büyük bir yaklaşma hızı uyduramasın.
     * Yaklaşma yok / çok yavaşsa null.
     */
    fun timeToCollisionS(
        distanceM: Float,
        rangeRateMps: Float,
        egoSpeedKmh: Float,
        minClosingMps: Float = 1.0f,
    ): Float? {
        if (!distanceM.isFinite() || !rangeRateMps.isFinite() || !egoSpeedKmh.isFinite()) return null
        if (distanceM <= 0f) return null
        val ego = max(0f, egoSpeedKmh) / 3.6f
        val closing = min(-rangeRateMps, ego + CLOSING_MARGIN_MPS)
        if (closing < minClosingMps) return null
        return distanceM / closing
    }
}
