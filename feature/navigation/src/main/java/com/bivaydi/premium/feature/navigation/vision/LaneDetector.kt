package com.bivaydi.premium.feature.navigation.vision

import kotlin.math.abs
import kotlin.random.Random

/** Tek karelik şerit sonucu. */
data class LaneDetection(val left: LaneFit?, val right: LaneFit?) {
    val confidence: Float get() = combinedConfidence(left, right)

    companion object {
        val NONE = LaneDetection(null, null)

        /** İki taraf varsa ortalama; tek taraf yarı ağırlık (merkez kaydırma için iki taraf gerekir). */
        fun combinedConfidence(l: LaneFit?, r: LaneFit?): Float = when {
            l != null && r != null -> (l.confidence + r.confidence) / 2f
            l != null -> l.confidence * 0.5f
            r != null -> r.confidence * 0.5f
            else -> 0f
        }
    }
}

/**
 * Klasik görüntü işlemeyle şerit çizgisi algılama (saf Kotlin, Android'siz).
 *
 * Girdi: satır-öncelikli parlaklık görüntüsü (0..255) [lum], [w]×[h].
 * Ufuk altındaki her satırda "koyu–parlak–koyu" yerel yatay kontrastla çizgi pikselleri bulunur
 * (eşik satır ortalamasına göre uyarlanır), merkeze göre sol/sağ ayrılır ve her taraf için
 * x = a·y² + b·y + c eğrisi basit RANSAC ile uydurulur. Çıktı normalize koordinatlardadır.
 */
class LaneDetector(
    private val minContrast: Int = 16,
    private val relContrast: Float = 0.25f,
    private val inlierTol: Double = 0.015,
    private val iterations: Int = 80,
    private val minPoints: Int = 12,
    seed: Int = 42,
) {
    private val rnd = Random(seed)

    fun detect(lum: IntArray, w: Int, h: Int, horizonFraction: Float): LaneDetection {
        if (w < 16 || h < 16 || lum.size < w * h) return LaneDetection.NONE
        val hy = (horizonFraction.coerceIn(0.05f, 0.9f) * h)
        val yStart = (hy + 0.06f * h).toInt().coerceIn(0, h - 1)
        val yEnd = (h * 0.97f).toInt().coerceIn(0, h - 1)
        if (yEnd - yStart < 8) return LaneDetection.NONE
        val step = maxOf(1, h / 135)
        val leftPts = ArrayList<DoubleArray>()
        val rightPts = ArrayList<DoubleArray>()
        val runs = ArrayList<Int>(16)
        var y = yStart
        while (y <= yEnd) {
            val frac = (y - hy) / (h - hy)
            val d = 2 + (frac * w * 0.02f).toInt()
            val row = y * w
            var sum = 0L
            for (x in 0 until w) sum += lum[row + x]
            val mean = sum.toFloat() / w
            val thr = maxOf(minContrast.toFloat(), relContrast * mean)
            runs.clear()
            var runStart = -1
            var x = d
            while (x < w - d) {
                val v = lum[row + x]
                val marked = v - lum[row + x - d] > thr && v - lum[row + x + d] > thr
                if (marked && runStart < 0) runStart = x
                if (!marked && runStart >= 0) {
                    val len = x - runStart
                    if (len <= 2 * d + 2) runs += (runStart + x - 1) / 2
                    runStart = -1
                }
                x++
            }
            // Çok fazla parça: doku/gürültü (çakıl, gölge) → satırı atla.
            if (runs.size in 1..8) {
                val ny = y.toDouble() / h
                for (cx in runs) {
                    val nx = cx.toDouble() / w
                    if (nx < 0.5) leftPts += doubleArrayOf(nx, ny) else rightPts += doubleArrayOf(nx, ny)
                }
            }
            y += step
        }
        val regionSpan = (yEnd - yStart).toDouble() / h
        return LaneDetection(
            fitSide(leftPts, isLeft = true, regionSpan = regionSpan),
            fitSide(rightPts, isLeft = false, regionSpan = regionSpan),
        )
    }

    private fun fitSide(pts: List<DoubleArray>, isLeft: Boolean, regionSpan: Double): LaneFit? {
        if (pts.size < minPoints) return null
        var best: DoubleArray? = null
        var bestCount = 0
        val n = pts.size
        repeat(iterations) {
            val p0 = pts[rnd.nextInt(n)]
            val p1 = pts[rnd.nextInt(n)]
            val p2 = pts[rnd.nextInt(n)]
            if (abs(p0[1] - p1[1]) < 0.02 || abs(p0[1] - p2[1]) < 0.02 || abs(p1[1] - p2[1]) < 0.02) return@repeat
            val m = solveExact(p0, p1, p2) ?: return@repeat
            if (!plausible(m, isLeft)) return@repeat
            var cnt = 0
            for (p in pts) if (abs(eval(m, p[1]) - p[0]) < inlierTol) cnt++
            if (cnt > bestCount) { bestCount = cnt; best = m }
        }
        val model = best ?: return null
        val inliers = pts.filter { abs(eval(model, it[1]) - it[0]) < inlierTol }
        if (inliers.size < minPoints) return null
        val refined = leastSquares(inliers)?.takeIf { plausible(it, isLeft) } ?: model
        val yTop = inliers.minOf { it[1] }
        val yBottom = inliers.maxOf { it[1] }
        val ratio = inliers.size.toDouble() / n
        val countScore = minOf(1.0, inliers.size / 30.0)
        val spanScore = minOf(1.0, (yBottom - yTop) / (0.4 * regionSpan).coerceAtLeast(1e-6))
        val conf = (ratio * countScore * spanScore).toFloat().coerceIn(0f, 1f)
        return LaneFit(refined[0], refined[1], refined[2], yTop.toFloat(), yBottom.toFloat(), conf)
    }

    /** Aşırı bükülme yok; alt kenarda çizgi kendi tarafında kalmalı. */
    private fun plausible(m: DoubleArray, isLeft: Boolean): Boolean {
        if (abs(m[0]) > 3.0) return false
        val xb = eval(m, 0.95)
        return if (isLeft) xb < 0.6 else xb > 0.4
    }

    companion object {
        fun eval(m: DoubleArray, y: Double): Double = m[0] * y * y + m[1] * y + m[2]

        /** Üç noktadan geçen x = a·y² + b·y + c. */
        fun solveExact(p0: DoubleArray, p1: DoubleArray, p2: DoubleArray): DoubleArray? =
            solve3(
                arrayOf(
                    doubleArrayOf(p0[1] * p0[1], p0[1], 1.0),
                    doubleArrayOf(p1[1] * p1[1], p1[1], 1.0),
                    doubleArrayOf(p2[1] * p2[1], p2[1], 1.0),
                ),
                doubleArrayOf(p0[0], p1[0], p2[0]),
            )

        /** En küçük kareler (normal denklemler). */
        fun leastSquares(pts: List<DoubleArray>): DoubleArray? {
            if (pts.size < 3) return null
            var s0 = 0.0; var s1 = 0.0; var s2 = 0.0; var s3 = 0.0; var s4 = 0.0
            var t0 = 0.0; var t1 = 0.0; var t2 = 0.0
            for (p in pts) {
                val x = p[0]; val y = p[1]; val y2 = y * y
                s0 += 1.0; s1 += y; s2 += y2; s3 += y2 * y; s4 += y2 * y2
                t0 += x; t1 += x * y; t2 += x * y2
            }
            return solve3(
                arrayOf(doubleArrayOf(s4, s3, s2), doubleArrayOf(s3, s2, s1), doubleArrayOf(s2, s1, s0)),
                doubleArrayOf(t2, t1, t0),
            )
        }

        /** 3×3 doğrusal sistem, kısmi pivotlu Gauss eleme. */
        fun solve3(a: Array<DoubleArray>, b: DoubleArray): DoubleArray? {
            val m = Array(3) { i -> doubleArrayOf(a[i][0], a[i][1], a[i][2], b[i]) }
            for (col in 0 until 3) {
                var piv = col
                for (r in col + 1 until 3) if (abs(m[r][col]) > abs(m[piv][col])) piv = r
                if (abs(m[piv][col]) < 1e-12) return null
                if (piv != col) { val t = m[piv]; m[piv] = m[col]; m[col] = t }
                for (r in 0 until 3) {
                    if (r == col) continue
                    val f = m[r][col] / m[col][col]
                    for (k in col until 4) m[r][k] -= f * m[col][k]
                }
            }
            val out = DoubleArray(3) { m[it][3] / m[it][it] }
            return if (out.all { it.isFinite() }) out else null
        }
    }
}

/**
 * Kareler arası üstel hareketli ortalama: titremeyi azaltır; tespit kaybolursa güven yavaşça düşer
 * (rota geometrisine yumuşak geri dönüş).
 */
class LaneSmoother(private val alpha: Double = 0.35, private val decay: Float = 0.75f) {
    var left: LaneFit? = null
        private set
    var right: LaneFit? = null
        private set

    val confidence: Float get() = LaneDetection.combinedConfidence(left, right)

    fun update(d: LaneDetection): LaneDetection {
        left = blend(left, d.left)
        right = blend(right, d.right)
        return LaneDetection(left, right)
    }

    fun reset() { left = null; right = null }

    private fun blend(prev: LaneFit?, cur: LaneFit?): LaneFit? {
        if (cur == null) {
            val p = prev ?: return null
            val c = p.confidence * decay
            return if (c < 0.1f) null else p.copy(confidence = c)
        }
        if (prev == null) return cur.copy(confidence = cur.confidence * alpha.toFloat() * 2f)
        // Ani büyük sıçrama: büyük olasılıkla yanlış eşleşme ya da şerit değişimi → yeniden başla, güveni düşük tut.
        if (abs(prev.xAt(0.9) - cur.xAt(0.9)) > 0.12) return cur.copy(confidence = cur.confidence * 0.4f)
        val k = alpha
        fun mix(a: Double, b: Double) = a + (b - a) * k
        fun mixF(a: Float, b: Float) = (a + (b - a) * k).toFloat()
        return LaneFit(
            mix(prev.a, cur.a), mix(prev.b, cur.b), mix(prev.c, cur.c),
            mixF(prev.yTop, cur.yTop), mixF(prev.yBottom, cur.yBottom), mixF(prev.confidence, cur.confidence),
        )
    }
}
