package com.bivaydi.premium.feature.media.sound

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.tan
import kotlin.math.tanh

/*
 * Kabin ses paketleri için küçük, ayırmasız (allocation-free) DSP yapı taşları. Saf Kotlin: Android'e bağımlı değil,
 * JUnit ile sınanır. Hepsi tek ses iş parçacığından çağrılır (iş parçacığı güvenliği gerekmez).
 */

internal const val TAU = 2.0 * PI

/** 0..1 aralığında dönen faz biriktirici. [step] sarma olduysa [wrapped] true olur. */
internal class Phase {
    var value = 0.0
        private set
    var wrapped = false
        private set

    fun step(freqHz: Double, sampleRate: Double): Double {
        value += freqHz / sampleRate
        wrapped = value >= 1.0
        if (wrapped) value -= value.toLong().toDouble()
        return value
    }
}

/** Örnek başına üstel yumuşatıcı (parametre "zipper" gürültüsünü önler). [timeSec] ≈ zaman sabiti. */
internal class Smoother(timeSec: Double, sampleRate: Double, initial: Double = 0.0) {
    private val a = exp(-1.0 / (timeSec.coerceAtLeast(1e-4) * sampleRate))
    var value = initial
        private set

    fun next(target: Double): Double {
        value = target + a * (value - target)
        return value
    }
}

/** Tek kutuplu alçak geçiren süzgeç. [setCutoff] blok başına çağrılır. */
internal class OnePoleLowpass(private val sampleRate: Double, cutoffHz: Double) {
    private var a = 0.0
    private var y = 0.0

    init { setCutoff(cutoffHz) }

    fun setCutoff(hz: Double) {
        val fc = hz.coerceIn(5.0, sampleRate * 0.45)
        a = 1.0 - exp(-TAU * fc / sampleRate)
    }

    fun process(x: Double): Double {
        y += a * (x - y)
        return y
    }
}

/** DC sızıntısını gideren tek kutuplu yüksek geçiren (≈ 20 Hz). */
internal class DcBlocker(sampleRate: Double, cutoffHz: Double = 20.0) {
    private val r = exp(-TAU * cutoffHz / sampleRate)
    private var x1 = 0.0
    private var y1 = 0.0

    fun process(x: Double): Double {
        val y = x - x1 + r * y1
        x1 = x
        y1 = y
        return y
    }
}

/** Topoloji korumalı durum değişkenli süzgeç (bant geçiren / alçak geçiren çıkışları). */
internal class Svf(private val sampleRate: Double) {
    private var a1 = 0.0
    private var a2 = 0.0
    private var a3 = 0.0
    private var ic1 = 0.0
    private var ic2 = 0.0
    var band = 0.0
        private set
    var low = 0.0
        private set

    fun set(cutoffHz: Double, q: Double) {
        val g = tan(PI * cutoffHz.coerceIn(10.0, sampleRate * 0.45) / sampleRate)
        val k = 1.0 / q.coerceAtLeast(0.1)
        a1 = 1.0 / (1.0 + g * (g + k))
        a2 = g * a1
        a3 = g * a2
    }

    fun process(x: Double) {
        val v3 = x - ic2
        val v1 = a1 * ic1 + a2 * v3
        val v2 = ic2 + a2 * ic1 + a3 * v3
        ic1 = 2.0 * v1 - ic1
        ic2 = 2.0 * v2 - ic2
        band = v1
        low = v2
    }
}

/** Hızlı xorshift32 beyaz gürültü, [-1, 1). Tohum sabit → testler belirlenimli. */
internal class Noise(seed: Int = 0x2545F491) {
    private var s = if (seed == 0) 1 else seed

    fun next(): Double {
        var x = s
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        s = x
        return x.toDouble() / 2147483648.0
    }
}

/** ±0,8'e kadar doğrusal, üstünde yumuşak doyum; çıkış her zaman [-1, 1] içinde. */
internal fun softClip(x: Double): Double {
    val ax = abs(x)
    if (ax <= 0.8) return x
    val y = 0.8 + 0.2 * tanh((ax - 0.8) / 0.2)
    return if (x < 0) -y else y
}
