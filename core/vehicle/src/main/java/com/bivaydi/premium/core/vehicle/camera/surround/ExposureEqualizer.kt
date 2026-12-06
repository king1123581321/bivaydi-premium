package com.bivaydi.premium.core.vehicle.camera.surround

import kotlin.math.abs

/**
 * Kamera başına pozlama kazancı eşitleme (Brown & Lowe kazanç dengelemesi, saf Kotlin).
 *
 * Komşu iki kameranın ortak (dikiş) bölgesindeki ortalama parlaklıkları [OverlapSample] olarak gelir.
 * En küçüklenen: Σ (g_a·L_a − g_b·L_b)² / σN² + Σ (1 − g_i)² / σg²  → 4×4 doğrusal sistem.
 * Sonuç [minGain]..[maxGain] aralığına kırpılır ve EMA ile yumuşatılır (ani parlaklık sıçraması olmaz).
 */
class ExposureEqualizer(
    val count: Int = 4,
    private val sigmaN: Float = 0.05f,
    private val sigmaG: Float = 0.15f,
    private val ema: Float = 0.15f,
    private val minGain: Float = 0.6f,
    private val maxGain: Float = 1.6f,
) {
    data class OverlapSample(val a: Int, val b: Int, val lumA: Float, val lumB: Float)

    private val smoothed = FloatArray(count) { 1f }
    val gains: FloatArray get() = smoothed.copyOf()

    fun reset() { smoothed.fill(1f) }

    /** Tek adım: hedef kazançları çözer, EMA ile yaklaşır, güncel (yumuşatılmış) kazançları döndürür. */
    fun update(samples: List<OverlapSample>): FloatArray {
        val target = solve(samples)
        for (i in 0 until count) smoothed[i] += ema * (target[i] - smoothed[i])
        return gains
    }

    /** Yumuşatmasız hedef kazançlar. */
    fun solve(samples: List<OverlapSample>): FloatArray {
        val n = count
        val a = Array(n) { DoubleArray(n) }
        val b = DoubleArray(n)
        val invN = 1.0 / (sigmaN * sigmaN)
        val invG = 1.0 / (sigmaG * sigmaG)
        for (i in 0 until n) { a[i][i] += invG; b[i] += invG }
        for (s in samples) {
            if (s.a !in 0 until n || s.b !in 0 until n || s.a == s.b) continue
            if (!(s.lumA > 0.01f && s.lumB > 0.01f)) continue   // karanlık/geçersiz örnek
            val la = s.lumA.toDouble(); val lb = s.lumB.toDouble()
            a[s.a][s.a] += la * la * invN
            a[s.b][s.b] += lb * lb * invN
            a[s.a][s.b] -= la * lb * invN
            a[s.b][s.a] -= la * lb * invN
        }
        val x = gauss(a, b) ?: return FloatArray(n) { 1f }
        return FloatArray(n) { x[it].toFloat().coerceIn(minGain, maxGain) }
    }

    private fun gauss(m: Array<DoubleArray>, v: DoubleArray): DoubleArray? {
        val n = v.size
        val a = Array(n) { m[it].copyOf() }
        val b = v.copyOf()
        for (col in 0 until n) {
            var piv = col
            for (r in col + 1 until n) if (abs(a[r][col]) > abs(a[piv][col])) piv = r
            if (abs(a[piv][col]) < 1e-12) return null
            if (piv != col) { val t = a[piv]; a[piv] = a[col]; a[col] = t; val tb = b[piv]; b[piv] = b[col]; b[col] = tb }
            for (r in col + 1 until n) {
                val f = a[r][col] / a[col][col]
                for (c in col until n) a[r][c] -= f * a[col][c]
                b[r] -= f * b[col]
            }
        }
        val x = DoubleArray(n)
        for (r in n - 1 downTo 0) {
            var s = b[r]
            for (c in r + 1 until n) s -= a[r][c] * x[c]
            x[r] = s / a[r][r]
        }
        return x
    }
}
