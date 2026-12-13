package com.bivaydi.premium.core.vehicle.tripcomputer

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt

enum class GradeSource(val label: String) {
    /** Basınç sensörü (göreli yükseklik) + GPS rakımı (mutlak, yavaş düzeltme). */
    FUSED("Basınç + GPS"),
    /** Yalnız GPS rakımı (gürültülü; yalnız güvenilir olduğunda gösterilir). */
    GPS("GPS rakımı"),
}

enum class GradeTrend { UPHILL, DOWNHILL, FLAT }

data class GradeReading(
    /** Eğim (%), yokuş yukarı pozitif. */
    val percent: Double,
    /** Eğim kestiriminin standart hatası (% puanı). */
    val stdErrPercent: Double,
    val source: GradeSource,
    /** Pencerenin yatay uzunluğu (m). */
    val spanM: Double,
) {
    val trend: GradeTrend get() = GradeEstimator.trendOf(percent)
}

/**
 * Yol eğimi kestirimi (%). Rakım, katedilen yatay mesafeye karşı son [windowM] metrede doğrusal regresyonla
 * eğimlenir. Basınç sensörü varsa göreli rakımın kaynağı odur (dm hassasiyetinde); GPS rakımı yalnız yavaş bir
 * tamamlayıcı filtreyle mutlak düzeyi düzeltir. Basınç yoksa GPS rakımı tek başına kullanılır ve standart hata
 * [maxStdErrPercent]'i aşıyorsa sonuç **gösterilmez** (null).
 */
class GradeEstimator(
    private val windowM: Double = 150.0,
    private val minSpanM: Double = 80.0,
    private val minSamples: Int = 4,
    private val maxGpsAccuracyM: Double = 20.0,
    private val maxStdErrPercent: Double = 1.5,
    /** Gerçek yollarda %30'u aşan eğim neredeyse yok; üstü ölçüm hatasıdır. */
    private val maxAbsPercent: Double = 30.0,
    /** GPS → basınç rakımı düzeltme katsayısı (örnek başına). */
    private val fuseAlpha: Double = 0.02,
) {
    private data class P(val distM: Double, val altM: Double)

    private val pts = ArrayDeque<P>()
    private var distM = 0.0
    private var baroOffset: Double? = null
    private var lastSource: GradeSource? = null

    /** Birleşik rakım (m); bilinmiyorsa null. Kalibrasyon bilgisi için. */
    var fusedAltitudeM: Double? = null
        private set

    fun reset() {
        pts.clear(); distM = 0.0; baroOffset = null; lastSource = null; fusedAltitudeM = null
    }

    /**
     * Bir adım: [deltaDistM] son örnekten bu yana yatay mesafe (araç dururken 0 verilmeli → örnek eklenmez).
     * [gpsAltM]/[gpsAccuracyM] GPS rakımı ve yatay doğruluğu; [pressureHpa] basınç sensörü.
     */
    fun feed(deltaDistM: Double, gpsAltM: Double?, gpsAccuracyM: Double?, pressureHpa: Double?): GradeReading? {
        val gpsOk = gpsAltM != null && gpsAltM.isFinite() &&
            gpsAccuracyM != null && gpsAccuracyM > 0 && gpsAccuracyM <= maxGpsAccuracyM
        val baroAlt = pressureHpa?.takeIf { it in 300.0..1100.0 }?.let { pressureToAltitudeM(it) }
        val source: GradeSource
        val alt: Double
        if (baroAlt != null) {
            source = GradeSource.FUSED
            var off = baroOffset ?: (if (gpsOk) gpsAltM!! - baroAlt else 0.0)
            if (gpsOk) off += fuseAlpha * (gpsAltM!! - (baroAlt + off))
            baroOffset = off
            alt = baroAlt + off
        } else if (gpsOk) {
            source = GradeSource.GPS
            alt = gpsAltM!!
        } else {
            return current()
        }
        fusedAltitudeM = alt
        // Kaynak değişirse (ör. basınç sensörü düştü) karışık seri olmasın.
        if (lastSource != null && lastSource != source) pts.clear()
        lastSource = source
        if (!deltaDistM.isFinite() || deltaDistM <= 0.0) return current()
        distM += deltaDistM
        pts.addLast(P(distM, alt))
        while (pts.size > minSamples && distM - pts[1].distM >= windowM) pts.removeFirst()
        return current()
    }

    /** Geçerli kestirim; yetersiz ya da güvenilmez veride null. */
    fun current(): GradeReading? {
        val src = lastSource ?: return null
        if (pts.size < minSamples) return null
        val span = pts.last().distM - pts.first().distM
        if (span < minSpanM) return null
        val fit = linearFit(pts.map { it.distM }, pts.map { it.altM }) ?: return null
        val pct = fit.first * 100.0
        val se = fit.second * 100.0
        if (!pct.isFinite() || abs(pct) > maxAbsPercent) return null
        if (src == GradeSource.GPS && se > maxStdErrPercent) return null
        return GradeReading(pct, se, src, span)
    }

    companion object {
        const val SEA_LEVEL_HPA = 1013.25
        const val FLAT_BAND_PERCENT = 2.0

        /** Uluslararası standart atmosfer: basınçtan rakım (m). (SensorManager.getAltitude ile aynı formül.) */
        fun pressureToAltitudeM(hpa: Double, seaLevelHpa: Double = SEA_LEVEL_HPA): Double =
            44330.0 * (1.0 - (hpa / seaLevelHpa).pow(1.0 / 5.255))

        fun trendOf(percent: Double): GradeTrend = when {
            percent >= FLAT_BAND_PERCENT -> GradeTrend.UPHILL
            percent <= -FLAT_BAND_PERCENT -> GradeTrend.DOWNHILL
            else -> GradeTrend.FLAT
        }

        /** En küçük kareler: (eğim, eğimin standart hatası). */
        fun linearFit(x: List<Double>, y: List<Double>): Pair<Double, Double>? {
            val n = x.size
            if (n < 3 || y.size != n) return null
            val mx = x.average()
            val my = y.average()
            var sxx = 0.0; var sxy = 0.0
            for (i in 0 until n) { val dx = x[i] - mx; sxx += dx * dx; sxy += dx * (y[i] - my) }
            if (sxx <= 1e-9) return null
            val slope = sxy / sxx
            val intercept = my - slope * mx
            var sse = 0.0
            for (i in 0 until n) { val r = y[i] - (intercept + slope * x[i]); sse += r * r }
            val se = sqrt(sse / (n - 2) / sxx)
            return slope to se
        }
    }
}
