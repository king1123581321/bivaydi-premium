package com.bivaydi.premium.core.vehicle.camera

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class FrameVerdict {
    /** Karar verilemez (karanlık/düz kare: gece, kapak, siyah ekran). Ne bozuk ne temiz sayılır. */
    UNKNOWN,
    CLEAN,
    CORRUPT,
}

/** Tek kare ölçümleri (hepsi 0..255 ölçeğinde ortalama mutlak farklar). */
data class FrameStats(
    /** Yatay komşu parlaklık farkı. */
    val lumaH: Float,
    /** Dikey (satırdan satıra) parlaklık farkı. */
    val lumaV: Float,
    /** Yatay komşu renk (Cb+Cr) farkı. */
    val chromaH: Float,
    /** Dikey komşu renk farkı. */
    val chromaV: Float,
    /** Ortalama renk doygunluğu (|Cb|+|Cr|). */
    val chromaMean: Float,
    /** Parlaklık standart sapması. */
    val lumaStd: Float,
    /** Belirgin yeşil baskın piksel oranı (YUV→RGB'de U/V = 0 → tamamen yeşil kare). */
    val greenFraction: Float,
    val verdict: FrameVerdict,
) {
    /** Yönsüz kenar anizotropisi: büyük eksen / küçük eksen. Doğal sahnede ~0,6–2; sürtülmüş (smear) tamponda ≫ 3. */
    val anisotropy: Float get() = max(lumaH, lumaV) / max(min(lumaH, lumaV), 0.5f)
}

/**
 * Kamera önizlemesi bozulma ölçütü (saf). Yanlış adım (stride) / desteklenmeyen boyut / yanlış biçim belirtileri:
 *  1. **Sürtünme (smear)**: tampon satırları kaydığı için bir eksende neredeyse hiç kenar yok, diğerinde çok
 *     → parlaklık anizotropisi büyük (tek başına ≥ 8; 2,5–8 arası yalnız aynı eksende renk şeridiyle birlikte —
 *     hareket bulanıklığı renk şeridi üretmez);
 *  2. **Renk şeritleri (gökkuşağı)**: renk (Cb/Cr) bir eksende satırdan satıra sıçrar, diğerinde düz;
 *  3. **Yeşil kare**: renk düzlemi boş okunur.
 * Karar eksenden bağımsızdır (kamera 90° döndürülmüş olabilir). Karanlık/düz karede [FrameVerdict.UNKNOWN].
 */
object PreviewCorruptionMetric {
    const val FLAT_LUMA_STD = 6f
    /** Tek başına yeterli sürtünme: viraj/hareket bulanıklığı (gece, uzun pozlama) ~3–5'e çıkabilir; bu yüzden yüksek. */
    const val SMEAR_STRONG = 8.0f
    const val SMEAR_MODERATE = 2.5f
    const val MIN_EDGE = 3f
    const val RAINBOW_MIN = 10f
    const val RAINBOW_RATIO = 2.0f
    const val RAINBOW_MIN_CHROMA = 18f
    const val GREEN_FRACTION = 0.85f

    /** [argb] satır öncelikli [w]×[h] (`Bitmap.getPixels` biçimi). */
    fun analyze(argb: IntArray, w: Int, h: Int): FrameStats {
        require(w >= 2 && h >= 2 && argb.size >= w * h) { "kare çok küçük" }
        val n = w * h
        val y = IntArray(n)
        val cb = IntArray(n)
        val cr = IntArray(n)
        var sumY = 0L
        var sumY2 = 0L
        var sumC = 0L
        var green = 0
        for (i in 0 until n) {
            val p = argb[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val l = (r * 77 + g * 150 + b * 29) shr 8
            y[i] = l
            cb[i] = b - l
            cr[i] = r - l
            sumY += l
            sumY2 += l.toLong() * l
            sumC += abs(b - l) + abs(r - l)
            if (g > r + 40 && g > b + 40) green++
        }
        var lh = 0L; var lv = 0L; var ch = 0L; var cv = 0L
        for (row in 0 until h) {
            val o = row * w
            for (x in 0 until w - 1) {
                val i = o + x
                lh += abs(y[i + 1] - y[i])
                ch += abs(cb[i + 1] - cb[i]) + abs(cr[i + 1] - cr[i])
            }
        }
        for (row in 0 until h - 1) {
            val o = row * w
            for (x in 0 until w) {
                val i = o + x
                lv += abs(y[i + w] - y[i])
                cv += abs(cb[i + w] - cb[i]) + abs(cr[i + w] - cr[i])
            }
        }
        val nh = (h * (w - 1)).toFloat()
        val nv = ((h - 1) * w).toFloat()
        val mean = sumY.toDouble() / n
        val std = sqrt(max(0.0, sumY2.toDouble() / n - mean * mean)).toFloat()
        val lumaH = lh / nh
        val lumaV = lv / nv
        val chromaH = ch / nh
        val chromaV = cv / nv
        val chromaMean = sumC.toFloat() / n
        val greenFraction = green.toFloat() / n
        val verdict = classify(lumaH, lumaV, chromaH, chromaV, chromaMean, std, greenFraction)
        return FrameStats(lumaH, lumaV, chromaH, chromaV, chromaMean, std, greenFraction, verdict)
    }

    internal fun classify(
        lumaH: Float, lumaV: Float, chromaH: Float, chromaV: Float, chromaMean: Float, lumaStd: Float, green: Float,
    ): FrameVerdict {
        if (green >= GREEN_FRACTION) return FrameVerdict.CORRUPT
        val edgeMax = max(lumaH, lumaV)
        val chromaMax = max(chromaH, chromaV)
        val chromaRatio = chromaMax / max(min(chromaH, chromaV), 0.5f)
        val rainbow = chromaMax >= RAINBOW_MIN && chromaRatio >= RAINBOW_RATIO && chromaMean >= RAINBOW_MIN_CHROMA
        if (lumaStd < FLAT_LUMA_STD && !rainbow) return FrameVerdict.UNKNOWN
        val aniso = edgeMax / max(min(lumaH, lumaV), 0.5f)
        val strongSmear = edgeMax >= MIN_EDGE && aniso >= SMEAR_STRONG
        val moderateSmear = edgeMax >= MIN_EDGE && aniso >= SMEAR_MODERATE
        // Renk şeritleri parlaklık sürtünmesiyle AYNI eksende olmalı (gökkuşağı çizgileri satır boyunca uzanır).
        val sameAxis = (lumaV >= lumaH) == (chromaV >= chromaH)
        return when {
            strongSmear -> FrameVerdict.CORRUPT
            moderateSmear && rainbow && sameAxis -> FrameVerdict.CORRUPT
            rainbow && chromaRatio >= RAINBOW_RATIO * 2 -> FrameVerdict.CORRUPT
            else -> FrameVerdict.CLEAN
        }
    }
}

/**
 * Önizleme sağlık izleyicisi (saf, zaman histerezisli). Örnekler ~2/sn gelir.
 *  - Bozuk kareler ≥ [corruptHoldMs] (varsayılan 2 sn) sürer ve en az [minCorruptSamples] örnek bozuksa → [Event.CORRUPT]
 *    (bir kez; sonra [reset] beklenir). Tek bir temiz kare diziyi bozmaz, art arda 2 temiz kare bozar.
 *  - Kesintisiz [verifyAfterMs] (varsayılan 20 sn) temiz → [Event.VERIFIED] (bir kez).
 *  - UNKNOWN (karanlık/düz) hiçbir sayacı etkilemez.
 */
class PreviewHealthTracker(
    private val corruptHoldMs: Long = 2_000L,
    private val minCorruptSamples: Int = 3,
    private val verifyAfterMs: Long = 20_000L,
) {
    enum class Event { CORRUPT, VERIFIED }

    private var corruptSince = -1L
    private var corruptCount = 0
    private var cleanRun = 0
    private var cleanSince = -1L
    private var corruptEmitted = false
    private var verifiedEmitted = false

    @Synchronized fun onSample(nowMs: Long, verdict: FrameVerdict): Event? {
        when (verdict) {
            FrameVerdict.UNKNOWN -> return null
            FrameVerdict.CORRUPT -> {
                cleanRun = 0
                cleanSince = -1L
                if (corruptSince < 0) corruptSince = nowMs
                corruptCount++
                if (!corruptEmitted && corruptCount >= minCorruptSamples && nowMs - corruptSince >= corruptHoldMs) {
                    corruptEmitted = true
                    return Event.CORRUPT
                }
            }
            FrameVerdict.CLEAN -> {
                cleanRun++
                if (cleanRun >= 2) { corruptSince = -1L; corruptCount = 0 }
                if (cleanSince < 0) cleanSince = nowMs
                if (!verifiedEmitted && !corruptEmitted && nowMs - cleanSince >= verifyAfterMs) {
                    verifiedEmitted = true
                    return Event.VERIFIED
                }
            }
        }
        return null
    }

    /** Yeni kamera oturumu / boyut. */
    @Synchronized fun reset() {
        corruptSince = -1L; corruptCount = 0; cleanRun = 0; cleanSince = -1L
        corruptEmitted = false; verifiedEmitted = false
    }
}
