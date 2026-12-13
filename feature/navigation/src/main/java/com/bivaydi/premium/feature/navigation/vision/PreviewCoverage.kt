package com.bivaydi.premium.feature.navigation.vision

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Önizleme kapsama ölçütü (saf): HAL kareyi istenenden küçük doldurursa (ör. 1280×720 görüntüyü 1920×1080 tampona
 * yazarsa) TextureView karesinin bir kenarında TEK RENK boş bant kalır; ekranda görüntü "yarım genişlikte / kayık"
 * görünür. Bu, görünüm matrisinden bağımsızdır (getBitmap görünüm matrisini uygulamaz). Ölçüt yalnız sol/sağ
 * sütun bantlarına bakar (gece gökyüzü/kaput gibi doğal tek düze satırlar yanlış alarm vermesin).
 */
object PreviewCoverage {
    /** Bant sayılacak sütunun en büyük parlaklık sapması. */
    const val BAND_STD = 2.0
    /** Bant sütunlarının kenar sütuna en büyük ortalama farkı. */
    const val BAND_MEAN_DIFF = 3.0
    /** Kalan görüntünün "dokulu" sayılacağı en küçük sapma (karanlık/düz kare ölçülmez). */
    const val TEXTURED_STD = 12.0
    /** Kısmi sayılacak en küçük bant oranı (genişliğin). */
    const val PARTIAL_FRACTION = 0.2f

    data class Result(val leftBand: Float, val rightBand: Float, val measurable: Boolean) {
        val partial: Boolean get() = measurable && maxOf(leftBand, rightBand) >= PARTIAL_FRACTION
        fun describe(): String = buildList {
            if (leftBand > 0f) add("solda %%%d boş".format((leftBand * 100).toInt()))
            if (rightBand > 0f) add("sağda %%%d boş".format((rightBand * 100).toInt()))
        }.joinToString(", ").ifEmpty { "tam" }
    }

    /** [argb] satır öncelikli w×h kare; satırlar [rowStep] adımla örneklenir. */
    fun analyze(argb: IntArray, w: Int, h: Int, rowStep: Int = 3): Result {
        if (w < 8 || h < 8 || argb.size < w * h) return Result(0f, 0f, false)
        val mean = DoubleArray(w)
        val std = DoubleArray(w)
        var n = 0
        for (y in 0 until h step rowStep) n++
        for (x in 0 until w) {
            var s = 0.0
            var s2 = 0.0
            var y = 0
            while (y < h) {
                val l = luma(argb[y * w + x]).toDouble()
                s += l; s2 += l * l
                y += rowStep
            }
            val m = s / n
            mean[x] = m
            std[x] = sqrt((s2 / n - m * m).coerceAtLeast(0.0))
        }
        fun band(fromLeft: Boolean): Int {
            val edge = if (fromLeft) 0 else w - 1
            var k = 0
            while (k < w) {
                val x = if (fromLeft) k else w - 1 - k
                if (std[x] > BAND_STD || abs(mean[x] - mean[edge]) > BAND_MEAN_DIFF) break
                k++
            }
            return k
        }
        val left = band(true)
        val right = band(false)
        if (left >= w) return Result(0f, 0f, false) // tamamen tek düze: karanlık/kapalı kare, ölçülemez
        // Kalan bölge dokulu mu (genel sapma)?
        var s = 0.0
        var s2 = 0.0
        var cnt = 0
        for (x in left until w - right) {
            s += mean[x]; s2 += std[x] * std[x] + mean[x] * mean[x]; cnt++
        }
        if (cnt == 0) return Result(0f, 0f, false)
        val m = s / cnt
        val restStd = sqrt((s2 / cnt - m * m).coerceAtLeast(0.0))
        if (restStd < TEXTURED_STD) return Result(0f, 0f, false)
        return Result(left.toFloat() / w, right.toFloat() / w, true)
    }

    private fun luma(p: Int): Int = (((p shr 16) and 0xFF) * 77 + ((p shr 8) and 0xFF) * 150 + (p and 0xFF) * 29) shr 8
}

/** Kısmi kapsama ≥ [holdMs] kesintisiz sürerse bir kez true (sıfırlanana kadar). Ölçülemeyen ya da tam örnek sayacı sıfırlar. */
class CoverageTracker(private val holdMs: Long = 2_000L) {
    private var since = -1L
    private var fired = false

    fun onSample(nowMs: Long, partial: Boolean): Boolean {
        if (!partial) { since = -1L; return false }
        if (since < 0L) since = nowMs
        if (!fired && nowMs - since >= holdMs) { fired = true; return true }
        return false
    }

    fun reset() { since = -1L; fired = false }
}
