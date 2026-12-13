package com.bivaydi.premium.core.ui.scene

import kotlin.math.floor

/**
 * Kuşbakışı-perspektif (2.5B) sahne izdüşümü — saf, Android'siz.
 *
 * Kendi aracımız [egoYFraction] satırında (mesafe 0) durur; mesafe arttıkça noktalar ufka ([horizonFraction])
 * yaklaşır ve küçülür: ölçek = d0 / (d + d0). Yanal metre, ego satırındaki "metre başına piksel" ile ölçeklenir.
 */
class ScenePerspective(
    val widthPx: Float,
    val heightPx: Float,
    val horizonFraction: Float = 0.30f,
    val egoYFraction: Float = 0.80f,
    /** Perspektif yumuşaklığı (m): küçük → daha dik derinlik. */
    val depthM: Float = 9f,
    /** Ego satırında ekran genişliğine sığacak yanal genişlik (m): ≈ 3 şerit + pay. */
    val visibleWidthM: Float = 13f,
) {
    val horizonY: Float get() = heightPx * horizonFraction
    val egoY: Float get() = heightPx * egoYFraction
    val centerX: Float get() = widthPx / 2f
    val pxPerMeterAtEgo: Float get() = if (visibleWidthM > 0f) widthPx / visibleWidthM else 0f

    /** Mesafeye göre ölçek (ego = 1, sonsuz = 0). Negatif mesafe (arkada) 1'in üstüne çıkar, sınırlanır. */
    fun scale(distanceM: Float): Float {
        val d = distanceM.coerceAtLeast(-depthM * 0.6f)
        return depthM / (d + depthM)
    }

    fun y(distanceM: Float): Float = horizonY + (egoY - horizonY) * scale(distanceM)

    fun x(lateralM: Float, distanceM: Float): Float = centerX + lateralM * pxPerMeterAtEgo * scale(distanceM)

    /** Ekranda [distanceM] uzaklıktaki [meters] genişliğin piksel karşılığı. */
    fun metersToPx(meters: Float, distanceM: Float): Float = meters * pxPerMeterAtEgo * scale(distanceM)
}

/** Hızla orantılı akan kesikli şerit çizgileri (saf). Kesik + boşluk = [periodM]. */
object StripeFlow {
    const val DASH_M = 3f
    const val PERIOD_M = 12f

    /** [phaseM] ileri kaydırılır: hız (km/s) × geçen süre; sonuç 0..[periodM). Durunca çizgiler durur. */
    fun advance(phaseM: Float, speedKmh: Float, dtMs: Long, periodM: Float = PERIOD_M): Float {
        if (periodM <= 0f) return 0f
        val v = if (speedKmh.isFinite()) speedKmh.coerceIn(0f, 250f) / 3.6f else 0f
        val dt = dtMs.coerceIn(0L, 500L) / 1000f // uzun duraklamada sıçrama yok
        val p = phaseM + v * dt
        return p - floor(p / periodM) * periodM
    }

    /**
     * Ekrandaki kesiklerin [from]..[to] m aralığındaki başlangıç/bitiş mesafeleri. Kesikler araca doğru akar
     * (faz arttıkça mesafe azalır).
     */
    fun dashes(phaseM: Float, fromM: Float, toM: Float, dashM: Float = DASH_M, periodM: Float = PERIOD_M): List<Pair<Float, Float>> {
        if (periodM <= 0f || toM <= fromM) return emptyList()
        val out = ArrayList<Pair<Float, Float>>()
        var start = fromM - (phaseM % periodM) - periodM
        while (start < toM) {
            val a = start.coerceAtLeast(fromM)
            val b = (start + dashM).coerceAtMost(toM)
            if (b > a) out += a to b
            start += periodM
        }
        return out
    }
}

/** Çizim hızı sınırlayıcı: en çok [maxFps] (≤ 30) kare/sn. 0 → durağan (yalnız veri değişince çizilir). */
class FrameLimiter(maxFps: Int = MAX_FPS) {
    val fps: Int = maxFps.coerceIn(0, MAX_FPS)
    private val periodExact: Double = if (fps <= 0) Double.MAX_VALUE else 1000.0 / fps
    private var dueMs: Double? = null

    val periodMs: Long get() = if (fps <= 0) Long.MAX_VALUE else 1000L / fps

    /**
     * Bu an kare çizilmeli mi. Bir sonraki kare zamanı sabit adımla ilerler (vsync titremesinde ortalama hız
     * [fps]'i aşmaz ve yarıya da düşmez); uzun bir boşluktan sonra yeniden hizalanır.
     */
    fun tryFrame(nowMs: Long): Boolean {
        if (fps <= 0) return false
        val now = nowMs.toDouble()
        val due = dueMs
        if (due != null && now < due - 1.0) return false
        dueMs = if (due == null || now - due > periodExact) now + periodExact else due + periodExact
        return true
    }

    companion object {
        const val MAX_FPS = 30
    }
}

/** Yağış/kar parçacıkları: indeks + zamandan belirlenimli konum (bellek ayırmadan; saf). */
object PrecipField {
    const val RAIN_COUNT = 70
    const val SNOW_COUNT = 55

    fun count(w: SceneWeather): Int = when (w) {
        SceneWeather.RAIN -> RAIN_COUNT
        SceneWeather.SNOW -> SNOW_COUNT
        SceneWeather.CLEAR -> 0
    }

    /** 0..1 arası sözde rastgele (i, tohum). */
    fun hash01(i: Int, seed: Int): Float {
        var h = i * 374761393 + seed * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0xFFFFFF) / 16777216f
    }

    /** [i]. parçacığın normalize (x, y) konumu (0..1). Yağmur hızlı ve eğik düşer, kar yavaş ve salınarak. */
    fun position(i: Int, tMs: Long, w: SceneWeather): Pair<Float, Float> {
        val speed = if (w == SceneWeather.SNOW) 0.00012f else 0.0011f
        val baseX = hash01(i, 1)
        val baseY = hash01(i, 2)
        val sp = speed * (0.7f + 0.6f * hash01(i, 3))
        val yRaw = baseY + (tMs % 100_000L) * sp
        val y = yRaw - floor(yRaw)
        val drift = if (w == SceneWeather.SNOW) {
            0.012f * kotlin.math.sin((tMs % 100_000L) / 900.0 + i).toFloat()
        } else {
            -0.06f * y
        }
        val xRaw = baseX + drift
        val x = xRaw - floor(xRaw)
        return x to y
    }
}
